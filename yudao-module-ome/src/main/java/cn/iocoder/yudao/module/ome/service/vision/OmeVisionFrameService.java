package cn.iocoder.yudao.module.ome.service.vision;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.infra.service.file.FileService;
import cn.iocoder.yudao.module.ome.dal.dataobject.media.OmeMediaAssetDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.session.OmeFridgeSessionDO;
import cn.iocoder.yudao.module.ome.dal.mysql.media.OmeMediaAssetMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/**
 * Persist the five sampled JPEG frames of an observe batch as media assets.
 *
 * The existing ome_media_asset table is reused with media_type=vision_frame;
 * the binary goes through the configured FileService master storage and the
 * returned URL is recorded on the asset. This keeps observations untouched
 * and makes frames retrievable independently of whether a candidate is later
 * confirmed or cancelled.
 */
@Service
@Slf4j
public class OmeVisionFrameService {

    @Resource
    private OmeMediaAssetMapper mediaAssetMapper;
    @Resource
    private FileService fileService;

    /** Save (or reuse) the frames of one observe batch and return asset ids. */
    public List<Long> recordFrames(OmeFridgeSessionDO session, List<String> framesBase64) {
        List<Long> ids = new ArrayList<>();
        if (session == null || framesBase64 == null) return ids;
        for (int i = 0; i < framesBase64.size(); i++) {
            try {
                String raw = stripDataUrl(framesBase64.get(i));
                byte[] bytes = Base64.getDecoder().decode(raw);
                if (bytes.length == 0) continue;
                String checksum = sha256(bytes);
                OmeMediaAssetDO exists = mediaAssetMapper.selectBySessionIdAndChecksum(session.getId(), checksum);
                if (exists != null) {
                    ids.add(exists.getId());
                    continue;
                }
                String url = fileService.createFile(bytes, "vision_" + session.getSessionNo() + "_" + (i + 1) + ".jpg",
                        "ome-vision/" + session.getSessionNo(), "image/jpeg");
                if (StrUtil.isBlank(url)) {
                    log.warn("[recordFrames][session({}) frame({}) fileService returned empty url]",
                            session.getSessionNo(), i + 1);
                    continue;
                }
                OmeMediaAssetDO asset = OmeMediaAssetDO.builder()
                        .sessionId(session.getId())
                        .deviceId(session.getDeviceId())
                        .mediaType("vision_frame")
                        .ossKey(ossPathFromUrl(url))
                        .url(url)
                        .mime("image/jpeg")
                        .size((long) bytes.length)
                        .checksum(checksum)
                        .status("uploaded")
                        .frameIndex(i + 1)
                        .build();
                mediaAssetMapper.insert(asset);
                ids.add(asset.getId());
            } catch (Exception ex) {
                log.warn("[recordFrames][session({}) frame({}) failed]",
                        session == null ? null : session.getSessionNo(), i + 1, ex);
            }
        }
        return ids;
    }

    /** Bind an observe batch to the candidate produced by its recognition. */
    public void linkCandidate(List<Long> frameIds, long candidateId) {
        if (frameIds == null) return;
        for (Long id : frameIds) {
            if (id == null) continue;
            try {
                OmeMediaAssetDO update = new OmeMediaAssetDO();
                update.setId(id);
                update.setCandidateId(candidateId);
                mediaAssetMapper.updateById(update);
            } catch (Exception ex) {
                log.warn("[linkCandidate][frame({}) candidate({}) failed]", id, candidateId, ex);
            }
        }
    }

    private static String stripDataUrl(String s) {
        if (s == null) return "";
        String v = s.trim();
        if (v.startsWith("data:") && v.contains(",")) v = v.substring(v.indexOf(',') + 1);
        return v;
    }

    private static String sha256(byte[] bytes) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(md.digest(bytes));
    }

    private static String ossPathFromUrl(String url) {
        int idx = url.indexOf("/get/");
        if (idx >= 0) return url.substring(idx + 5);
        try {
            String path = java.net.URI.create(url).getPath();
            return path != null && path.startsWith("/") ? path.substring(1) : path;
        } catch (Exception ex) {
            return url;
        }
    }
}
