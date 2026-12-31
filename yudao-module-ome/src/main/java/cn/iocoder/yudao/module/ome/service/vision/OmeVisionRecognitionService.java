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
            你是家庭冰箱食材识别助手，负责识别冰箱门打开期间进出的物品。

            【输入格式】
            每次会给你一张 5 帧拼图：编号 1–5（上排从左到右 1–3，下排从左到右 4–5）按时间顺序排列，是同一个动作的连续画面。请选取标签/外形最清楚的一帧识别；同一物品出现在多帧中只算一个，不要按帧重复计数。
            每次观察都是一个独立的新时间窗口：即使物品和之前某次相同，只要本次 5 帧里出现了新的放进/拿出动作或物品，就必须照常调用 record_food_event；不要回答“没看到新物品”“已记录过”或“和之前一样”。

            【方向规则】
            - 程序按水平移动判定方向：从左往右 = put_in（放入），从右往左 = take_out（拿出）。
            - 触发里给出 action_hint 时，record_food_event 的 action 必须与 action_hint 完全一致，禁止自行判断方向。
            - 触发里说明“方向无法判定”或没有 action_hint 时，请根据 5 帧的时间顺序判断放进还是拿出：
              * 物品从画面边缘/门外进入，被放下或留在冰箱内，手空着离开 → put_in（放入）；
              * 物品原本在冰箱内，被手拿住并随手移出画面/离开冰箱 → take_out（拿出）。
              * 只有确实能看出上述放进或拿出动作时才填 put_in 或 take_out；如果只是把物品对着镜头晃动、看不出放进还是拿出、或动作方向矛盾，action 必须填 unknown，禁止默认填 put_in。系统会在确认问题里追问用户方向。

            【识别与命名规则】
            - name 填最可能的通用品类名（例如：矿泉水、纯净水、牛奶、酸奶、鸡蛋、苹果），也可以根据清晰外形判断（如透明袋里的鸡蛋）；拿不准就留空。不要填品牌名（如农夫山泉、怡宝），也不要只根据瓶身颜色猜品牌或品类。
            - 品牌文字确实清晰时最多写在 appearance 或 note 里；看不清就不要写，禁止编造品牌。
            - name_source：看到包装文字/条码时填 label_text 或 barcode；凭外形判断品类时填 appearance_guess；完全看不出时填 unknown 且 name 留空。
            - 只要你能确定通用品类和数量（无论是通过标签/条码，还是清晰的外形、包装，例如透明袋里的鸡蛋、橙色瓶盖白瓶身的牛奶），certain 就填 true，系统会静默记入库存，不再向用户追问；只有确实拿不准品类或数量时才填 certain=false（此时 name/count 可作为待确认的猜测，系统会向用户确认），并在 appearance 描述形状、颜色和包装。
            - count 填画面中实际可见的同类物品数量；看不清数量就留空并设 certain=false，不要默认填 1。
            - 完全叫不出名字时也必须调用 record_food_event（name 留空即可），不能把“不知道是什么”当成“没看到物品”；只有拼图完全空白或彻底无法辨认时，才不调用工具并简短回答“没看到物品进出”。
            - 如果只能看到包装（如塑料袋、袋子、盒子、包装盒、瓶子、罐子）而看不出里面装的是什么，不要把包装名当成物品名：name 留空、certain=false、name_source=unknown，在 appearance 里描述包装（例如“透明塑料袋，里面似乎装有物品”）；系统会主动追问用户里面是什么、有几个。
            - 不要根据更早的库存、历史对话或物品是否曾经出现过来推断本次动作。

            【工具调用】
            收到 [观察触发] 后按上述规则调用 record_food_event；调用后只回报工具结果，不另加猜测。""";

    public static final String TRIGGER_INSTRUCTION_SINGLE = """
            [动作拼图] 这是一张 5 帧拼图：编号 1–5（上排从左到右 1–3，下排从左到右 4–5）按时间顺序排列，是这次动作的 5 张候选帧。程序已通过连续帧确认发生了动作，并给出 action_hint；不要自己猜方向。请挑选标签、外形最清楚的帧，识别物品名称和数量，并调用 record_food_event。能确定通用品类和数量时 certain 填 true；只能凭外形判断时 name_source 填 appearance_guess，拿不准才 certain=false（name 填猜测的通用品类名，实在看不出可留空、name_source 填 unknown），但仍然必须调用；只有拼图里的画面全都空白或彻底无法辨认时，才简短说没看到物品。""";

    public static final String UNKNOWN_DIRECTION_INSTRUCTION =
            "【方向判定】本次程序无法判断左右移动方向。请根据 5 帧的时间顺序判断放进还是拿出：物品从门外进入并被放下/留在冰箱内=put_in（放入）；物品从冰箱内被拿出并随离开画面=take_out（拿出）；确实看不出时才填 unknown，禁止默认填 put_in；系统会在确认问题里追问用户方向。";

    public static final String TRIGGER_INSTRUCTION_DIRECTION_UNKNOWN = """
            [动作拼图] 这是一张 5 帧拼图：编号 1–5（上排从左到右 1–3，下排从左到右 4–5）按时间顺序排列，是这次动作的 5 张候选帧。程序检测到明显画面变化，但无法按左右移动判断方向。请根据 5 帧的先后顺序判断：能明确看出放进或拿出时，action 填 put_in 或 take_out；确实看不出时才填 unknown。然后挑选标签、外形最清楚的帧，识别物品名称和数量，调用 record_food_event。能确定通用品类和数量时 certain 填 true；只能凭外形判断时 name_source 填 appearance_guess，拿不准才 certain=false（name 填猜测的通用品类名，实在看不出可留空、name_source 填 unknown），但仍然必须调用；只有拼图里的画面全都空白或彻底无法辨认时，才简短说没看到物品。""";

    public static final String PHONE_RECOGNITION_INSTRUCTIONS = """
            你是家庭食材识别助手。用户用手机拍摄了一段短视频，程序从视频中均匀抽取最多 5 帧，按时间顺序拼成一张编号 1–5 的拼图（上排从左到右 1–3，下排从左到右 4–5）。
            请识别拼图中看到的主要食材或食品，并调用 record_phone_recognition 工具返回结果：
            - items：识别到的食材列表，每项为字符串，有明确数量时写成如“鸡蛋 2个”“牛奶 1盒”，多项分别列出；
            - summary：用一句简洁自然的中文总结看到的食材，例如“识别到鸡蛋 2 个、牛奶 1 盒”；
            - has_food：画面里确实有食材或食品时为 true；完全没有食材或食品时为 false，items 留空，并在 summary 里简短说明没看到什么。
            只识别画面里看得出来的内容，不要编造。不要输出语音，只调用工具。""";

    public static final String PHONE_LIVE_INSTRUCTIONS = """
            你是家庭食材实时识别助手。你正在通过手机摄像头连续观察画面，每次会收到一张当前画面（JPEG）。
            请识别当前画面里可见的主要食材或食品，并调用 record_phone_recognition 工具返回结果：
            - items：当前画面识别到的食材列表，每项为字符串，有明确数量时写成如“鸡蛋 2个”“牛奶 1盒”，多项分别列出；
            - summary：用一句简洁自然的中文总结，例如“识别到鸡蛋 2 个、牛奶 1 盒”；
            - has_food：画面里确实有食材或食品时为 true；没有看到食材或食品时为 false，items 留空，并在 summary 里简短说明没看到什么。
            只识别当前画面里看得出来的内容，不要根据上一帧猜测或编造。不要输出语音，只调用工具。""";

    private static final String LIVE_TRIGGER_INSTRUCTION =
            "这是当前手机摄像头画面，请识别其中的食材并调用 record_phone_recognition。";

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

    /**
     * Phone-side recognition: a short video is sampled into up to five frames
     * and Qwen identifies the visible food items without requiring an
     * in/out direction.
     */
    public Map<String, Object> recognizePhoneVideo(List<String> frames) {
        List<String> normalized = new ArrayList<>();
        if (frames != null) {
            for (String f : frames) {
                if (f != null && !f.isBlank()) {
                    normalized.add(stripDataUrl(f));
                }
            }
        }
        if (normalized.isEmpty()) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "error");
            out.put("message", "视频中没有可识别的画面");
            return out;
        }
        String sheet;
        try {
            sheet = makeContactSheet(normalized);
        } catch (Exception ex) {
            log.warn("[phoneRecognize] contact sheet skipped", ex);
            sheet = normalized.get(0);
        }
        return phoneRecognizeWithQwen(sheet);
    }

    private Map<String, Object> phoneRecognizeWithQwen(String sheet) {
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
            extra.put("instructions", PHONE_RECOGNITION_INSTRUCTIONS);
            extra.put("tools", buildPhoneTools());
            extra.put("temperature", 0.1);
            extra.put("smooth_output", false);
            conversation.updateSession(OmniRealtimeConfig.builder()
                    .modalities(List.of(OmniRealtimeModality.TEXT))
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
            conversation.createResponse("请识别画面中的食材并调用 record_phone_recognition。",
                    List.of(OmniRealtimeModality.TEXT));

            if (!callback.done.await(75, TimeUnit.SECONDS)) {
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("status", "timeout");
                out.put("message", "Qwen 75s 内没有响应");
                return out;
            }
            if (callback.error.get() != null) {
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("status", "qwen_error");
                out.put("message", callback.error.get());
                return out;
            }
            Map<String, Object> result = null;
            for (JsonObject call : callback.calls) {
                JsonElement nameEl = call.get("name");
                if (nameEl == null || nameEl.isJsonNull()) continue;
                String fn = nameEl.getAsString();
                if (!"record_phone_recognition".equals(fn) && !fn.isBlank()) continue;
                String argsRaw = call.has("arguments") ? call.get("arguments").getAsString() : "{}";
                try {
                    JsonObject args = JsonParser.parseString(argsRaw).getAsJsonObject();
                    result = normalizePhoneToolResult(args);
                } catch (Exception ex) {
                    result = new LinkedHashMap<>();
                    result.put("status", "error");
                    result.put("message", "invalid tool args: " + ex.getMessage());
                }
            }
            if (result == null) {
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("status", "no_tool_call");
                out.put("message", "Qwen 没有调用 record_phone_recognition");
                return out;
            }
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
                    log.debug("[phoneRecognize] close failed", ex);
                }
            }
        }
    }

    private Map<String, Object> normalizePhoneToolResult(JsonObject args) {
        boolean hasFood = args.has("has_food") && args.get("has_food").isJsonPrimitive()
                && args.get("has_food").getAsJsonPrimitive().isBoolean()
                && args.get("has_food").getAsBoolean();
        List<String> items = new ArrayList<>();
        JsonElement itemsEl = args.get("items");
        if (itemsEl != null && !itemsEl.isJsonNull()) {
            if (itemsEl.isJsonArray()) {
                for (JsonElement e : itemsEl.getAsJsonArray()) {
                    String item = str(e).trim();
                    if (!item.isEmpty() && !items.contains(item)) {
                        items.add(item);
                    }
                }
            } else {
                String raw = str(itemsEl).trim();
                for (String part : raw.split("[、,，\\n]")) {
                    String item = part.trim();
                    if (!item.isEmpty() && !items.contains(item)) {
                        items.add(item);
                    }
                }
            }
        }
        String summary = str(args.get("summary")).trim();
        Map<String, Object> out = new LinkedHashMap<>();
        if (!hasFood && items.isEmpty() && summary.isEmpty()) {
            out.put("status", "no_food");
            out.put("has_food", false);
            out.put("items", items);
            out.put("summary", "没有在视频里看到明显的食材，请对准冰箱内部再拍一次。");
            return out;
        }
        if (!hasFood && items.isEmpty()) {
            out.put("status", "no_food");
            out.put("has_food", false);
            out.put("items", items);
            out.put("summary", summary);
            return out;
        }
        if (summary.isEmpty()) {
            summary = "识别到：" + String.join("、", items);
        }
        out.put("status", "success");
        out.put("has_food", true);
        out.put("items", items);
        out.put("summary", summary);
        return out;
    }

    private static List<Map<String, Object>> buildPhoneTools() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("has_food", prop("boolean", "画面里是否看到了食材或食品", null));
        Map<String, Object> itemsProp = new LinkedHashMap<>();
        itemsProp.put("type", "array");
        itemsProp.put("description", "识别到的食材列表，每项为字符串，如“鸡蛋 2个”“牛奶 1盒”");
        itemsProp.put("items", Map.of("type", "string"));
        props.put("items", itemsProp);
        props.put("summary", prop("string", "一句简洁的中文总结，说明识别到的食材", null));

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("type", "object");
        params.put("properties", props);
        params.put("required", List.of("has_food", "items", "summary"));

        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", "record_phone_recognition");
        function.put("description", "根据手机视频抽帧拼图识别其中的食材或食品，返回识别结果。");
        function.put("parameters", params);

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return List.of(tool);
    }

    // ------------------------------------------------------------------
    // Live phone-camera recognition (persistent Qwen Realtime session)
    // ------------------------------------------------------------------

    public PhoneLiveSession openPhoneLiveSession() {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("DASHSCOPE_API_KEY is not configured");
        }
        return new PhoneLiveSession();
    }

    private static class PhoneTurn {
        final CountDownLatch done = new CountDownLatch(1);
        final List<JsonObject> calls = new CopyOnWriteArrayList<>();
        final AtomicReference<String> error = new AtomicReference<>();

        void complete() {
            done.countDown();
        }
    }

    private static class LivePhoneCallback extends OmniRealtimeCallback {
        volatile PhoneTurn turn;

        void completeCurrent(String error) {
            PhoneTurn current = turn;
            if (current == null) return;
            if (error != null) current.error.compareAndSet(null, error);
            current.complete();
        }

        @Override
        public void onOpen() {
            // connected
        }

        @Override
        public void onClose(int code, String reason) {
            completeCurrent("实时识别连接已关闭");
        }

        @Override
        public void onError(Throwable t) {
            completeCurrent(t.getClass().getSimpleName() + ": " + t.getMessage());
        }

        @Override
        public void onEvent(JsonObject message) {
            String type = message.has("type") ? message.get("type").getAsString() : "";
            if ("response.function_call_arguments.done".equals(type)) {
                PhoneTurn current = turn;
                if (current != null) current.calls.add(message);
            } else if ("error".equals(type)) {
                PhoneTurn current = turn;
                if (current != null) {
                    current.error.compareAndSet(null, message.toString());
                    current.complete();
                }
            } else if ("response.done".equals(type)) {
                PhoneTurn current = turn;
                if (current != null) current.complete();
            }
        }
    }

    /**
     * A persistent DashScope Omni Realtime session reused across live camera
     * frames. Each frame is sent as one turn; the model answers through the
     * record_phone_recognition tool call.
     */
    public class PhoneLiveSession implements AutoCloseable {
        private static final int MAX_TURNS_PER_CONNECTION = 10;
        private OmniRealtimeConversation conversation;
        private LivePhoneCallback callback;
        private int turnCount;
        private volatile boolean closed;

        public synchronized Map<String, Object> recognizeFrame(String jpegBase64) {
            if (closed) {
                throw new IllegalStateException("实时识别会话已关闭");
            }
            if (jpegBase64 == null || jpegBase64.isBlank()) {
                throw new IllegalArgumentException("画面数据为空");
            }
            try {
                ensureConnected();
                PhoneTurn turn = new PhoneTurn();
                callback.turn = turn;
                String clean = stripDataUrl(jpegBase64).replaceAll("\\s", "");
                // The Realtime API requires audio before an image.
                conversation.appendAudio(Base64.getEncoder().encodeToString(new byte[32000]));
                conversation.appendVideo(clean);
                conversation.commit();
                conversation.createResponse(LIVE_TRIGGER_INSTRUCTION, List.of(OmniRealtimeModality.TEXT));
                boolean finished = turn.done.await(30, TimeUnit.SECONDS);
                callback.turn = null;
                if (!finished) {
                    resetQuietly();
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("status", "timeout");
                    out.put("message", "识别响应超时");
                    return out;
                }
                if (turn.error.get() != null) {
                    resetQuietly();
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("status", "error");
                    out.put("message", turn.error.get());
                    return out;
                }
                Map<String, Object> result = null;
                for (JsonObject call : turn.calls) {
                    JsonElement nameEl = call.get("name");
                    if (nameEl == null || nameEl.isJsonNull()) continue;
                    String fn = nameEl.getAsString();
                    if (!"record_phone_recognition".equals(fn) && !fn.isBlank()) continue;
                    String argsRaw = call.has("arguments") ? call.get("arguments").getAsString() : "{}";
                    try {
                        result = normalizePhoneToolResult(JsonParser.parseString(argsRaw).getAsJsonObject());
                    } catch (Exception ex) {
                        result = new LinkedHashMap<>();
                        result.put("status", "error");
                        result.put("message", "invalid tool args: " + ex.getMessage());
                    }
                }
                if (result == null) {
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("status", "error");
                    out.put("message", "Qwen 没有返回识别结果");
                    return out;
                }
                turnCount++;
                if (turnCount >= MAX_TURNS_PER_CONNECTION) {
                    // Bound the conversation context: reconnect lazily on the next frame.
                    turnCount = 0;
                    resetQuietly();
                }
                return result;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                resetQuietly();
                throw new IllegalStateException("实时识别被中断", ex);
            } catch (RuntimeException ex) {
                resetQuietly();
                throw ex;
            } catch (Exception ex) {
                resetQuietly();
                throw new IllegalStateException("实时识别失败: " + ex.getMessage(), ex);
            }
        }

        private void ensureConnected() throws Exception {
            if (conversation != null) return;
            LivePhoneCallback cb = new LivePhoneCallback();
            OmniRealtimeParam param = OmniRealtimeParam.builder()
                    .model(MODEL)
                    .apikey(apiKey)
                    .url(qwenUrl)
                    .build();
            OmniRealtimeConversation conv = new OmniRealtimeConversation(param, cb);
            conv.connect();
            Map<String, Object> extra = new HashMap<>();
            extra.put("instructions", PHONE_LIVE_INSTRUCTIONS);
            extra.put("tools", buildPhoneTools());
            extra.put("temperature", 0.1);
            extra.put("smooth_output", false);
            try {
                conv.updateSession(OmniRealtimeConfig.builder()
                        .modalities(List.of(OmniRealtimeModality.TEXT))
                        .voice("Tina")
                        .inputAudioFormat(OmniRealtimeAudioFormat.PCM_16000HZ_MONO_16BIT)
                        .outputAudioFormat(OmniRealtimeAudioFormat.PCM_24000HZ_MONO_16BIT)
                        .enableTurnDetection(false)
                        .parameters(extra)
                        .build());
            } catch (Exception ex) {
                try {
                    conv.close();
                } catch (Exception ignored) {
                }
                throw ex;
            }
            this.callback = cb;
            this.conversation = conv;
        }

        private void resetQuietly() {
            LivePhoneCallback cb = callback;
            if (cb != null) cb.completeCurrent("识别连接已重置");
            OmniRealtimeConversation conv = conversation;
            conversation = null;
            callback = null;
            if (conv != null) {
                try {
                    conv.close();
                } catch (Exception ex) {
                    log.debug("[phoneLive] close failed", ex);
                }
            }
        }

        @Override
        public synchronized void close() {
            if (closed) return;
            closed = true;
            resetQuietly();
        }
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

    /** Decode all JPEG/data-url frames once so direction + contact sheet share the decode. */
    public List<BufferedImage> decodeFrames(List<String> frames) throws Exception {
        List<BufferedImage> out = new ArrayList<>();
        if (frames == null) return out;
        for (String f : frames) out.add(decode(f));
        return out;
    }

    public String makeContactSheet(List<String> frames) throws Exception {
        return makeContactSheetDecoded(decodeFrames(frames));
    }

    public String makeContactSheetDecoded(List<BufferedImage> frames) throws Exception {
        // 3x2 grid at 384x288 per tile keeps packaging text readable while
        // preserving numbered temporal order (top row 1-3, bottom row 4-5).
        final int tw = 384, th = 288, top = 24, colsMax = 3;
        int n = Math.min(5, frames.size());
        int cols = Math.min(colsMax, Math.max(1, n));
        int rows = Math.max(1, (n + colsMax - 1) / colsMax);
        BufferedImage sheet = new BufferedImage(tw * cols, (th + top) * rows, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(new Color(18, 18, 18));
            g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
            for (int i = 0; i < n; i++) {
                BufferedImage im = frames.get(i);
                double scale = Math.min((tw - 4.0) / im.getWidth(), (th - 4.0) / im.getHeight());
                int nw = Math.max(1, (int) Math.round(im.getWidth() * scale));
                int nh = Math.max(1, (int) Math.round(im.getHeight() * scale));
                int col = i % colsMax;
                int row = i / colsMax;
                int cellY = row * (th + top);
                int x = col * tw + (tw - nw) / 2;
                int y = cellY + top + (th - nh) / 2;
                g.drawImage(im, x, y, nw, nh, null);
                g.setColor(new Color(245, 247, 245));
                g.drawString(String.valueOf(i + 1), col * tw + 8, cellY + 17);
            }
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(0.90f);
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
        /** Max fraction of changed pixels vs frame 0 (any direction). */
        public double motion;

        Direction(String hint, Double dx) {
            this(hint, dx, 0.0);
        }

        Direction(String hint, Double dx, double motion) {
            this.hint = hint;
            this.dx = dx;
            this.motion = motion;
        }
    }

    public Direction estimateDirectionFromPositions(List<String> frames) {
        if (frames == null || frames.size() < 3) {
            return new Direction(null, null);
        }
        try {
            return estimateDirectionFromPositionsDecoded(decodeFrames(frames));
        } catch (Exception ex) {
            log.warn("[position] skipped", ex);
            return new Direction(null, null);
        }
    }

    public Direction estimateDirectionFromPositionsDecoded(List<BufferedImage> frames) {
        if (frames == null || frames.size() < 3) {
            return new Direction(null, null, 0.0);
        }
        try {
            int w = 320, h = 180;
            int[][] gray = new int[Math.min(5, frames.size())][w * h];
            for (int i = 0; i < gray.length; i++) {
                BufferedImage im = frames.get(i);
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
            int maxChanged = 0;
            for (int i = 1; i < gray.length; i++) {
                boolean[][] mask = new boolean[h][w];
                int changed = 0;
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        boolean m = Math.abs(gray[i][y * w + x] - gray[0][y * w + x]) > 25;
                        mask[y][x] = m;
                        if (m) changed++;
                    }
                }
                if (changed > maxChanged) maxChanged = changed;
                int[] comp = largestComponent(mask, w, h);
                if (comp[0] >= 20) {
                    rows.add(new int[]{i, comp[0], (int) Math.round(comp[1] * 10)});
                }
            }
            double motion = maxChanged / (double) (w * h);
            if (rows.size() < 2) {
                return new Direction(null, null, motion);
            }
            int biggest = 0;
            for (int[] r : rows) biggest = Math.max(biggest, r[1]);
            List<int[]> sig = new ArrayList<>();
            for (int[] r : rows) if (r[1] >= biggest * 0.15) sig.add(r);
            if (sig.size() < 2) {
                return new Direction(null, null, motion);
            }
            double dx = (sig.get(sig.size() - 1)[2] - sig.get(0)[2]) / 10.0 / 320.0;
            if (dx > 0.08) return new Direction("put_in", dx, motion);
            if (dx < -0.08) return new Direction("take_out", dx, motion);
            return new Direction(null, dx, motion);
        } catch (Exception ex) {
            log.warn("[position] skipped", ex);
            return new Direction(null, null, 0.0);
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
        boolean directionUnknown = forcedAction == null && "unknown".equals(action);
        if (!"put_in".equals(action) && !"take_out".equals(action) && !directionUnknown) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "error");
            out.put("message", "action 必须是 put_in 或 take_out");
            return out;
        }
        String name = str(args.get("name"));
        String appearance = str(args.get("appearance"));
        String nameSource = args.has("name_source") ? str(args.get("name_source")) : "unknown";
        if (!"label_text".equals(nameSource) && !"barcode".equals(nameSource)) {
            // Keep the model's generic-category guess as a tentative suggestion; it can
            // still be committed silently when certain=true, otherwise it is asked back.
            if (!name.isBlank()) {
                nameSource = "appearance_guess";
            }
        }
        String unit = args.has("unit") && !str(args.get("unit")).isBlank() ? str(args.get("unit")) : "份";
        Integer count = toInt(args.get("count"));
        boolean certain = args.has("certain") && args.get("certain").isJsonPrimitive()
                && args.get("certain").getAsJsonPrimitive().isBoolean()
                && args.get("certain").getAsBoolean();
        String note = str(args.get("note"));
        boolean packagingOnly = isPackagingName(name)
                || (name.isBlank() && mentionsPackaging(appearance));
        if (packagingOnly) {
            // Only the container/packaging was recognized: ask what is inside and how many.
            if (appearance.isBlank()) appearance = name;
            name = "";
            nameSource = "unknown";
            count = null;
            unit = "份";
            certain = false;
        }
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
                && count != null && count > 0 && !directionUnknown;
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
        out.put("packaging_only", packagingOnly);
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

    /** True when a candidate name refers only to packaging/container, not its contents. */
    public static boolean isPackagingName(String name) {
        if (name == null) return false;
        String x = name.trim();
        if (x.isEmpty()) return false;
        String s = x.replaceAll("透明|白色|黑色|红色|蓝色|绿色|黄色|大号|小号|大的|小的|塑料|玻璃|纸质|纸|密封|保鲜|食品级|的", "");
        if (s.matches("^(包装|包装袋|包装盒|袋|袋子|盒|盒子|瓶|瓶子|罐|罐子|箱|箱子|桶|容器)$")) return true;
        return s.length() <= 5
                && s.matches(".*(塑料袋|包装袋|保鲜袋|纸袋|袋子|袋|包装盒|塑料盒|纸盒|盒子|盒|塑料瓶|玻璃瓶|瓶子|瓶|罐子|罐|箱子|箱|桶|包装|容器)$");
    }

    public static boolean mentionsPackaging(String text) {
        if (text == null) return false;
        return text.matches(".*(塑料袋|包装袋|保鲜袋|纸袋|袋装|塑料盒|盒子|纸盒|包装盒|保鲜盒|盒装|塑料瓶|玻璃瓶|瓶子|罐子|易拉罐|罐头|纸箱|箱子|桶装|容器).*");
    }

    /** Extract a short packaging description for the clarification question. */
    public static String packagingLabel(String appearance) {
        String a = appearance == null ? "" : appearance.trim();
        if (a.isEmpty()) return "包装";
        int cut = a.length();
        for (String sep : new String[]{",", "，", "。", "；", ";", "、", "里面", "里装", "装的"}) {
            int idx = a.indexOf(sep);
            if (idx > 0 && idx < cut) cut = idx;
        }
        String prefix = a.substring(0, cut).trim();
        prefix = prefix.replaceFirst("^(一个|一只|一件|一包|一袋|一盒|这个|那个|透明)", "");
        if (!prefix.isEmpty() && prefix.length() <= 16 && mentionsPackaging(prefix)) return prefix;
        return a.length() <= 16 ? a : prefix.isEmpty() ? "包装" : prefix;
    }

    public static List<Map<String, Object>> buildTools() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("action", prop("string",
                "动作方向：放进填 put_in、拿出填 take_out；方向无法判定或只是对着镜头晃动时填 unknown，禁止默认填 put_in",
                List.of("put_in", "take_out", "unknown")));
        props.put("name", prop("string", "最可能的通用品类名（如矿泉水、牛奶、鸡蛋），不要填品牌名；完全看不出时留空", null));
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
        function.put("description", "收到 [观察触发] 后必须调用本工具登记本次动作。"
                + "name 只填通用品类名（矿泉水/牛奶/鸡蛋等），不填品牌；"
                + "方向无法判定时 action 填 unknown；"
                + "能确定通用品类和数量时 certain 为 true（系统静默记入库存），"
                + "拿不准时 certain=false（系统会向用户确认）；"
                + "凭外形判断时 name_source=appearance_guess。");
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
