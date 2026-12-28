package cn.iocoder.yudao.module.ome.service.vision;

import com.alibaba.dashscope.audio.omni.OmniRealtimeCallback;
import com.alibaba.dashscope.audio.omni.OmniRealtimeConfig;
import com.alibaba.dashscope.audio.omni.OmniRealtimeConversation;
import com.alibaba.dashscope.audio.omni.OmniRealtimeAudioFormat;
import com.alibaba.dashscope.audio.omni.OmniRealtimeModality;
import com.alibaba.dashscope.audio.omni.OmniRealtimeParam;
import com.alibaba.dashscope.exception.NoApiKeyException;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Java port of the former Python qwen_vision.py recognizer.
 *
 * Pipeline: five JPEG base64 frames -> contact sheet -> direction -> Qwen
 * Omni-Realtime (DashScope Java SDK) -> record_food_event tool call ->
 * normalized event map.  No Python sidecar / 127.0.0.1:8010 is involved.
 */
@Service
@Slf4j
public class OmeVisionRecognitionService {

    public static final String MODEL = "qwen3.8-omni-flash-realtime";

    @Value("${DASHSCOPE_API_KEY:}")
    private String apiKey;

    @Value("${ome.vision.qwen-url:wss://dashscope.aliyuncs.com/api-ws/v1/realtime}")
    private String qwenUrl;

    public static final String SYSTEM_INSTRUCTIONS = """
            你是家庭冰箱管家演示助手。
            动作方向由程序按水平移动判定：从左往右 = put_in（放入），从右往左 = take_out（拿出）。程序会在 [观察触发] 里给出 action_hint；你调用 record_food_event 时 action 必须和 action_hint 一致，不要自己判断方向。
            程序会把一次动作的 5 张连续帧拼成一张横向拼图发给你（从左到右按时间顺序，编号 1–5），并通过 action_hint 给出方向。请从拼图中找看得最清楚的一帧，识别物品并调用 record_food_event；不能因为认不出名称就跳过调用。看不清名称或数量时把 certain 设 false。只有所有帧都完全空白、或彻底看不出任何物品时，才简短回答“没看到物品进出”。
            只有画面能清楚看到包装文字或条码，并且名称、数量都明确时，certain 才能是 true，name_source 必须是 label_text 或 barcode。只凭外形猜、名称/数量不清时必须 certain=false，而且 name 留空，name_source 填 unknown，只在 appearance 描述看到的形状和颜色，不要先猜一个食品名。
            完全叫不出名字也照样必须调用 record_food_event（name 留空即可）；不要把“不知道它是什么”当成“没看到物品”。
            不要根据更早的库存、对话历史或物品是否曾经出现过来推断本次动作。
            调用 record_food_event 后只回报工具结果，不另加猜测。""";

    public static final String TRIGGER_INSTRUCTION_SINGLE = """
            [动作拼图] 这是一张拼图：从左到右按时间顺序，编号 1–5，是这次动作的 5 张候选帧。程序已通过连续帧确认发生了动作，并给出 action_hint；不要自己猜方向。请挑选标签、外形最清楚的帧，识别物品名称和数量，并调用 record_food_event。如果只能描述外形，certain 设 false、name 留空、name_source 填 unknown，但仍然必须调用；只有拼图里的画面全都空白或彻底无法辨认时，才简短说没看到物品。""";

    public static final Map<String, String> ACTION_HINT_INSTRUCTIONS = Map.of(
            "put_in", "【方向判定】物体在画面中从左往右移动 → 本次为 put_in（放入）。record_food_event 的 action 必须填 put_in。",
            "take_out", "【方向判定】物体在画面中从右往左移动 → 本次为 take_out（拿出）。record_food_event 的 action 必须填 take_out。");

    /**
     * Returns the same inner result map as the former Python recognize():
     * committed / need_confirmation plus normalized fields, or
     * direction_unknown / no_tool_call / timeout / qwen_error.
     */
    public Map<String, Object> recognize(List<String> frames, String inputActionHint) {
        List<String> normalized = new ArrayList<>();
        for (String f : frames) {
            normalized.add(stripDataUrl(f));
        }
        Direction direction = estimateDirectionFromPositions(normalized);
        String hint = direction.hint;
        if (hint == null && inputActionHint != null
                && ("put_in".equals(inputActionHint) || "take_out".equals(inputActionHint))) {
            hint = inputActionHint;
        }
        if (hint == null) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "direction_unknown");
            out.put("message", "没看清左右方向，无法判断放入/拿出");
            out.put("dx", direction.dx);
            return out;
        }

        String sheet;
        try {
            sheet = makeContactSheet(normalized);
        } catch (Exception ex) {
            log.warn("[recognize] contact sheet skipped", ex);
            sheet = null;
        }
        if (sheet == null) {
            sheet = normalized.isEmpty() ? null : normalized.get(0);
        }
        if (sheet == null) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "direction_unknown");
            out.put("message", "没有可识别的图片");
            out.put("dx", direction.dx);
            return out;
        }
        return recognizeWithQwen(sheet, hint, direction.dx);
    }

    // ------------------------------------------------------------------
    // Contact sheet + direction (pure Java, no OpenCV)
    // ------------------------------------------------------------------

    private static String stripDataUrl(String frame) {
        if (frame == null) {
            return "";
        }
        String s = frame.trim();
        int comma = s.indexOf(',');
        return s.startsWith("data:") && comma >= 0 ? s.substring(comma + 1) : s;
    }

    private BufferedImage decode(String base64OrDataUrl) throws Exception {
        String clean = stripDataUrl(base64OrDataUrl).replaceAll("\\s", "");
        byte[] bytes = Base64.getMimeDecoder().decode(clean);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
        if (image == null) {
            throw new IllegalArgumentException("frame is not a readable image");
        }
        return image;
    }

    public String makeContactSheet(List<String> frames) throws Exception {
        final int tw = 256, th = 144, top = 24;
        int n = Math.min(5, frames.size());
        BufferedImage sheet = new BufferedImage(tw * n, th + top, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(new Color(18, 18, 18));
            g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
            for (int i = 0; i < n; i++) {
                BufferedImage im = decode(frames.get(i));
                double scale = Math.min((tw - 4.0) / im.getWidth(), (th - 4.0) / im.getHeight());
                int nw = Math.max(1, (int) Math.round(im.getWidth() * scale));
                int nh = Math.max(1, (int) Math.round(im.getHeight() * scale));
                int x = i * tw + (tw - nw) / 2;
                int y = top + (th - nh) / 2;
                g.drawImage(im, x, y, nw, nh, null);
                g.setColor(new Color(245, 247, 245));
                g.drawString(String.valueOf(i + 1), i * tw + 8, 17);
            }
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(0.88f);
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            writer.write(null, new IIOImage(sheet, null, null), param);
        } finally {
            writer.dispose();
        }
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    public static class Direction {
        public String hint;
        public Double dx;

        Direction(String hint, Double dx) {
            this.hint = hint;
            this.dx = dx;
        }
    }

    public Direction estimateDirectionFromPositions(List<String> frames) {
        if (frames == null || frames.size() < 3) {
            return new Direction(null, null);
        }
        try {
            int w = 320, h = 180;
            int[][] gray = new int[Math.min(5, frames.size())][w * h];
            for (int i = 0; i < gray.length; i++) {
                BufferedImage im = decode(frames.get(i));
                BufferedImage scaled = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = scaled.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(im, 0, 0, w, h, null);
                g.dispose();
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        int rgb = scaled.getRGB(x, y);
                        int r = (rgb >> 16) & 0xff, gg = (rgb >> 8) & 0xff, b = rgb & 0xff;
                        gray[i][y * w + x] = (299 * r + 587 * gg + 114 * b) / 1000;
                    }
                }
            }
            List<int[]> rows = new ArrayList<>(); // [i, area, cx10]
            for (int i = 1; i < gray.length; i++) {
                boolean[][] mask = new boolean[h][w];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        mask[y][x] = Math.abs(gray[i][y * w + x] - gray[0][y * w + x]) > 25;
                    }
                }
                int[] comp = largestComponent(mask, w, h);
                if (comp[0] >= 20) {
                    rows.add(new int[]{i, comp[0], (int) Math.round(comp[1] * 10)});
                }
            }
            if (rows.size() < 2) {
                return new Direction(null, null);
            }
            int biggest = 0;
            for (int[] r : rows) biggest = Math.max(biggest, r[1]);
            List<int[]> sig = new ArrayList<>();
            for (int[] r : rows) if (r[1] >= biggest * 0.15) sig.add(r);
            if (sig.size() < 2) {
                return new Direction(null, null);
            }
            double dx = (sig.get(sig.size() - 1)[2] - sig.get(0)[2]) / 10.0 / 320.0;
            if (dx > 0.08) return new Direction("put_in", dx);
            if (dx < -0.08) return new Direction("take_out", dx);
            return new Direction(null, dx);
        } catch (Exception ex) {
            log.warn("[position] skipped", ex);
            return new Direction(null, null);
        }
    }

    /** Largest 8-connected component: returns {area, centroidX}. */
    private int[] largestComponent(boolean[][] mask, int w, int h) {
        boolean[][] seen = new boolean[h][w];
        int[] queue = new int[w * h];
        int bestArea = 0;
        double bestCx = 0;
        for (int y0 = 0; y0 < h; y0++) {
            for (int x0 = 0; x0 < w; x0++) {
                if (!mask[y0][x0] || seen[y0][x0]) continue;
                int head = 0, tail = 0;
                queue[tail++] = y0 * w + x0;
                seen[y0][x0] = true;
                int area = 0;
                long sumX = 0;
                while (head < tail) {
                    int p = queue[head++];
                    int y = p / w, x = p % w;
                    area++;
                    sumX += x;
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int yy = y + dy, xx = x + dx;
                            if (yy < 0 || yy >= h || xx < 0 || xx >= w) continue;
                            if (mask[yy][xx] && !seen[yy][xx]) {
                                seen[yy][xx] = true;
                                queue[tail++] = yy * w + xx;
                            }
                        }
                    }
                }
                if (area > bestArea) {
                    bestArea = area;
                    bestCx = (double) sumX / area;
                }
            }
        }
        return new int[]{bestArea, (int) Math.round(bestCx)};
    }

    // ------------------------------------------------------------------
    // Qwen Realtime via official DashScope Java SDK
    // ------------------------------------------------------------------

    private Map<String, Object> recognizeWithQwen(String sheet, String hint, Double dx) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("DASHSCOPE_API_KEY is not configured");
        }
        VisionCallback callback = new VisionCallback();
        OmniRealtimeConversation conversation = null;
        try {
            OmniRealtimeParam param = OmniRealtimeParam.builder()
                    .model(MODEL)
                    .apikey(apiKey)
                    .url(qwenUrl)
                    .build();
            conversation = new OmniRealtimeConversation(param, callback);
            conversation.connect();

            Map<String, Object> extra = new HashMap<>();
            extra.put("instructions", SYSTEM_INSTRUCTIONS);
            extra.put("tools", buildTools());
            extra.put("temperature", 0.1);
            extra.put("smooth_output", false);
            conversation.updateSession(OmniRealtimeConfig.builder()
                    .modalities(Arrays.asList(OmniRealtimeModality.AUDIO, OmniRealtimeModality.TEXT))
                    .voice("Tina")
                    .inputAudioFormat(OmniRealtimeAudioFormat.PCM_16000HZ_MONO_16BIT)
                    .outputAudioFormat(OmniRealtimeAudioFormat.PCM_24000HZ_MONO_16BIT)
                    .enableTurnDetection(false)
                    .parameters(extra)
                    .build());

            // The Realtime API requires audio before an image.
            conversation.appendAudio(Base64.getEncoder().encodeToString(new byte[32000]));
            conversation.appendVideo(sheet);
            conversation.commit();
            conversation.createResponse(ACTION_HINT_INSTRUCTIONS.get(hint) + "\n" + TRIGGER_INSTRUCTION_SINGLE,
                    Collections.singletonList(OmniRealtimeModality.TEXT));

            if (!callback.done.await(75, TimeUnit.SECONDS)) {
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("status", "timeout");
                out.put("message", "Qwen 75s 内没有响应");
                out.put("hint", hint);
                return out;
            }
            if (callback.error.get() != null) {
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("status", "qwen_error");
                out.put("message", callback.error.get());
                out.put("hint", hint);
                return out;
            }
            Map<String, Object> result = null;
            for (JsonObject call : callback.calls) {
                JsonElement nameEl = call.get("name");
                if (nameEl == null || nameEl.isJsonNull() || nameEl.getAsString().isBlank()) continue;
                String argsRaw = call.has("arguments") ? call.get("arguments").getAsString() : "{}";
                try {
                    JsonObject args = JsonParser.parseString(argsRaw).getAsJsonObject();
                    result = normalizeToolResult(args, hint);
                } catch (Exception ex) {
                    result = new LinkedHashMap<>();
                    result.put("status", "error");
                    result.put("message", "invalid tool args: " + ex.getMessage());
                }
            }
            if (result == null) {
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("status", "no_tool_call");
                out.put("hint", hint);
                out.put("dx", dx);
                out.put("message", "Qwen 没有调用 record_food_event");
                return out;
            }
            result.put("direction_hint", hint);
            result.put("direction_dx", dx);
            return result;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Qwen vision call interrupted", ex);
        } catch (NoApiKeyException ex) {
            throw new IllegalStateException("DashScope API key invalid or missing", ex);
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Qwen vision call failed: " + ex.getMessage(), ex);
        } finally {
            if (conversation != null) {
                try {
                    conversation.close();
                } catch (Exception ex) {
                    log.debug("[recognize] close failed", ex);
                }
            }
        }
    }

    private static class VisionCallback extends OmniRealtimeCallback {
        final CountDownLatch done = new CountDownLatch(1);
        final List<JsonObject> calls = new CopyOnWriteArrayList<>();
        final AtomicReference<String> error = new AtomicReference<>();

        @Override
        public void onOpen() {
            // connected
        }

        @Override
        public void onClose(int code, String reason) {
            done.countDown();
        }

        @Override
        public void onError(Throwable t) {
            error.compareAndSet(null, t.getClass().getSimpleName() + ": " + t.getMessage());
            done.countDown();
        }

        @Override
        public void onEvent(JsonObject message) {
            String type = message.has("type") ? message.get("type").getAsString() : "";
            if ("response.function_call_arguments.done".equals(type)) {
                calls.add(message);
            } else if ("error".equals(type)) {
                error.compareAndSet(null, message.toString());
                done.countDown();
            } else if ("response.done".equals(type)) {
                done.countDown();
            }
        }
    }

    public Map<String, Object> normalizeToolResult(JsonObject args, String forcedAction) {
        String action = ("put_in".equals(forcedAction) || "take_out".equals(forcedAction))
                ? forcedAction : str(args.get("action"));
        if (!"put_in".equals(action) && !"take_out".equals(action)) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "error");
            out.put("message", "action 必须是 put_in 或 take_out");
            return out;
        }
        String name = str(args.get("name"));
        String appearance = str(args.get("appearance"));
        String nameSource = args.has("name_source") ? str(args.get("name_source")) : "unknown";
        if (!"label_text".equals(nameSource) && !"barcode".equals(nameSource)) {
            name = "";
        }
        String unit = args.has("unit") && !str(args.get("unit")).isBlank() ? str(args.get("unit")) : "份";
        Integer count = toInt(args.get("count"));
        boolean certain = args.has("certain") && args.get("certain").isJsonPrimitive()
                && args.get("certain").getAsJsonPrimitive().isBoolean()
                && args.get("certain").getAsBoolean();
        String note = str(args.get("note"));
        boolean blank = name.isEmpty() && count == null
                && (appearance.isEmpty() || containsAny(appearance + " " + note,
                "无明显", "无变化", "没看到", "未看到", "没有看到", "看不到"));
        if (blank) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "no_visible_change");
            out.put("message", "没有可见物品变化，本次不登记。");
            return out;
        }
        boolean verified = certain && !name.isEmpty()
                && ("label_text".equals(nameSource) || "barcode".equals(nameSource))
                && count != null && count > 0;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", verified ? "committed" : "need_confirmation");
        out.put("action", action);
        out.put("name", name);
        out.put("count", count);
        out.put("unit", unit);
        out.put("certain", certain);
        out.put("name_source", nameSource);
        out.put("appearance", appearance);
        out.put("note", note);
        out.put("verified", verified);
        return out;
    }

    private static String str(JsonElement e) {
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    private static Integer toInt(JsonElement e) {
        if (e == null || e.isJsonNull()) return null;
        try {
            return e.getAsJsonPrimitive().isNumber() ? e.getAsInt() : Integer.parseInt(e.getAsString().trim());
        } catch (Exception ex) {
            return null;
        }
    }

    private static boolean containsAny(String s, String... needles) {
        for (String n : needles) if (s.contains(n)) return true;
        return false;
    }

    public static List<Map<String, Object>> buildTools() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("action", prop("string", null, List.of("put_in", "take_out")));
        props.put("name", prop("string", "候选物品名；说不准时留空", null));
        props.put("count", prop("integer", null, null));
        props.put("unit", prop("string", null, null));
        props.put("certain", prop("boolean", null, null));
        props.put("name_source", prop("string", null, List.of("label_text", "barcode", "appearance_guess", "unknown")));
        props.put("appearance", prop("string", null, null));
        props.put("note", prop("string", null, null));

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("type", "object");
        params.put("properties", props);
        params.put("required", List.of("action", "certain", "name_source", "appearance"));

        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", "record_food_event");
        function.put("description", "收到 [观察触发] 后，必须调用本工具登记冰箱物品进出事件。"
                + "只有看到清晰包装文字/条码并且数量明确时，certain 才能为 true；"
                + "只能凭外形猜、看不清名称或数量时必须为 false。");
        function.put("parameters", params);

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return List.of(tool);
    }

    private static Map<String, Object> prop(String type, String description, List<String> enums) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", type);
        if (description != null) p.put("description", description);
        if (enums != null) p.put("enum", enums);
        return p;
    }
}
