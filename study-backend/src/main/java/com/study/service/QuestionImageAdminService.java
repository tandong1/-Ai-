package com.study.service;

import com.amazonaws.auth.AWSStaticCredentialsProvider;
import com.amazonaws.auth.BasicAWSCredentials;
import com.amazonaws.client.builder.AwsClientBuilder.EndpointConfiguration;
import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.AmazonS3ClientBuilder;
import com.amazonaws.services.s3.model.ObjectMetadata;
import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.study.entity.Question;
import com.study.entity.QuestionImage;
import com.study.mapper.QuestionMapper;
import com.study.vo.RecentQuestionVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Iterator;

@Service
@RequiredArgsConstructor
public class QuestionImageAdminService {
    private final QuestionMapper questions;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    @Value("${question.storage.enabled:false}") private boolean enabled;
    @Value("${question.storage.bucket:mini-program-nephew}") private String bucket;
    @Value("${question.storage.region:cn-north-1}") private String region;
    @Value("${question.storage.endpoint:https://s3.cn-north-1.jdcloud-oss.com}") private String endpoint;
    @Value("${question.storage.public-base-url:https://mini-program-nephew.s3.cn-north-1.jdcloud-oss.com}") private String publicBase;
    @Value("${question.storage.prefix:learning/questions/}") private String prefix;
    @Value("${question.storage.access-key-id:}") private String accessKey;
    @Value("${question.storage.secret-access-key:}") private String secretKey;

    /** Recent editable question type, including already delivered rows for inspection. */
    public List<RecentQuestionVO> recent() {
        return jdbc.query("SELECT id,user_id,subject,LEFT(question_text,120) AS question_text,"
                        + "generated_date,media_locked,is_used FROM questions "
                        + "WHERE question_type='choice' ORDER BY id DESC LIMIT 20",
                (rs, row) -> {
                    RecentQuestionVO item = new RecentQuestionVO();
                    item.setId(rs.getLong("id"));
                    item.setUserId(rs.getLong("user_id"));
                    item.setSubject(rs.getString("subject"));
                    item.setQuestionText(rs.getString("question_text"));
                    java.sql.Date date = rs.getDate("generated_date");
                    item.setGeneratedDate(date == null ? null : date.toLocalDate());
                    item.setMediaLocked(rs.getBoolean("media_locked") || rs.getBoolean("is_used"));
                    return item;
                });
    }

    public Map<String, Object> get(long id) {
        Question q = questions.selectById(id);
        if (q == null) throw error(HttpStatus.NOT_FOUND, "题目不存在");
        Map<String, Object> data = new HashMap<>();
        data.put("id", id);
        data.put("questionText", q.getQuestionText());
        data.put("analysis", q.getAnalysis());
        data.put("questionType", q.getQuestionType());
        data.put("questionImages", previews(q.getQuestionImages()));
        data.put("analysisImages", previews(q.getAnalysisImages()));
        data.put("mediaVersion", q.getMediaVersion());
        data.put("mediaLocked", Boolean.TRUE.equals(q.getMediaLocked()) || Boolean.TRUE.equals(q.getIsUsed()));
        data.put("uploadEnabled", enabled && configured());
        return data;
    }

    public Map<String, Object> upload(long questionId, String usage, MultipartFile file) {
        if (!enabled || !configured()) throw error(HttpStatus.SERVICE_UNAVAILABLE, "题目图片上传未启用");
        if (!"question".equals(usage) && !"analysis".equals(usage)) throw error(HttpStatus.BAD_REQUEST, "图片区域无效");
        Question q = questions.selectById(questionId);
        if (q == null) throw error(HttpStatus.NOT_FOUND, "题目不存在");
        if (Boolean.TRUE.equals(q.getMediaLocked()) || Boolean.TRUE.equals(q.getIsUsed()))
            throw error(HttpStatus.CONFLICT, "题目已投放，不能修改图片");
        if (!"choice".equals(q.getQuestionType())) throw error(HttpStatus.BAD_REQUEST, "仅支持选择题图片");
        if (file == null || file.isEmpty()) throw error(HttpStatus.BAD_REQUEST, "请选择图片");
        if (file.getSize() > 10L * 1024 * 1024) throw error(HttpStatus.PAYLOAD_TOO_LARGE, "单张图片不能超过 10 MiB");

        byte[] raw;
        try { raw = file.getBytes(); } catch (Exception ex) { throw error(HttpStatus.BAD_REQUEST, "无法读取图片"); }
        boolean jpeg = raw.length > 3 && (raw[0] & 255) == 255 && (raw[1] & 255) == 216 && (raw[2] & 255) == 255;
        boolean png = raw.length > 8 && (raw[0] & 255) == 137 && raw[1] == 80 && raw[2] == 78 && raw[3] == 71;
        if (!jpeg && !png) throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "仅支持 JPEG 或 PNG 图片");
        BufferedImage decoded;
        try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(raw))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "图片无法解码");
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream);
                String format = reader.getFormatName();
                if (!(jpeg && format.equalsIgnoreCase("JPEG")) && !(png && format.equalsIgnoreCase("PNG")))
                    throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "图片格式不匹配");
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width > 10000 || height > 10000 || (long) width * height > 20_000_000L)
                    throw error(HttpStatus.PAYLOAD_TOO_LARGE, "图片尺寸超限");
                decoded = reader.read(0);
            } finally { reader.dispose(); }
        } catch (ResponseStatusException ex) { throw ex; }
        catch (Exception ex) { throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "图片无法解码"); }
        if (decoded == null) throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "图片无法解码");

        int orientation = 1;
        if (jpeg) {
            try {
                ExifIFD0Directory exif = ImageMetadataReader.readMetadata(new ByteArrayInputStream(raw))
                        .getFirstDirectoryOfType(ExifIFD0Directory.class);
                if (exif != null && exif.containsTag(ExifIFD0Directory.TAG_ORIENTATION))
                    orientation = exif.getInt(ExifIFD0Directory.TAG_ORIENTATION);
            } catch (Exception ignored) { /* malformed EXIF is discarded by re-encoding */ }
        }
        BufferedImage normalized = orient(decoded, orientation, jpeg);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(normalized, jpeg ? "jpg" : "png", out))
                throw new IllegalStateException("No image encoder");
        } catch (Exception ex) { throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "图片处理失败"); }
        byte[] bytes = out.toByteArray();
        if (bytes.length > 10L * 1024 * 1024) throw error(HttpStatus.PAYLOAD_TOO_LARGE, "处理后图片超过 10 MiB");

        String id = UUID.randomUUID().toString();
        String key = prefix + questionId + "/" + usage + "/" + id + (jpeg ? ".jpg" : ".png");
        String type = jpeg ? "image/jpeg" : "image/png";
        jdbc.update("INSERT INTO question_image_assets (id,question_id,usage_type,object_key,content_type,width,height,size_bytes,status) VALUES (?,?,?,?,?,?,?,?,?)",
                id, questionId, usage, key, type, normalized.getWidth(), normalized.getHeight(), bytes.length, "uploading");
        AmazonS3 s3 = null;
        try {
            s3 = AmazonS3ClientBuilder.standard()
                    .withEndpointConfiguration(new EndpointConfiguration(endpoint, region))
                    .withCredentials(new AWSStaticCredentialsProvider(new BasicAWSCredentials(accessKey, secretKey)))
                    .build();
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentType(type);
            metadata.setContentLength(bytes.length);
            s3.putObject(bucket, key, new ByteArrayInputStream(bytes), metadata);
            ObjectMetadata stored = s3.getObjectMetadata(bucket, key);
            if (stored.getContentLength() != bytes.length || !type.equalsIgnoreCase(stored.getContentType()))
                throw new IllegalStateException("Stored object metadata mismatch");
            jdbc.update("UPDATE question_image_assets SET status='ready' WHERE id=?", id);
        } catch (Exception ex) {
            jdbc.update("UPDATE question_image_assets SET status='failed' WHERE id=?", id);
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "图片存储暂不可用，请稍后重试");
        } finally { if (s3 != null) s3.shutdown(); }
        QuestionImage image = new QuestionImage();
        image.setAssetId(id); image.setObjectKey(key); image.setWidth(normalized.getWidth());
        image.setHeight(normalized.getHeight()); image.setSizeBytes((long) bytes.length);
        image.setContentType(type); image.setAlt("");
        return preview(image);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> save(long id, JsonNode body) {
        if (body == null || !body.has("mediaVersion") || !body.get("mediaVersion").canConvertToInt()
                || !body.has("questionImages") || !body.get("questionImages").isArray()
                || !body.has("analysisImages") || !body.get("analysisImages").isArray())
            throw error(HttpStatus.BAD_REQUEST, "请提供版本号和两组图片数组");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id,question_text,question_type,media_version,media_locked,is_used FROM questions WHERE id=? FOR UPDATE", id);
        if (rows.isEmpty()) throw error(HttpStatus.NOT_FOUND, "题目不存在");
        Map<String, Object> row = rows.get(0);
        Object locked = row.get("media_locked");
        Object used = row.get("is_used");
        if (Boolean.TRUE.equals(locked) || (locked instanceof Number && ((Number) locked).intValue() != 0)
                || Boolean.TRUE.equals(used) || (used instanceof Number && ((Number) used).intValue() != 0))
            throw error(HttpStatus.CONFLICT, "题目已投放，不能修改图片");
        if (((Number) row.get("media_version")).intValue() != body.get("mediaVersion").asInt())
            throw error(HttpStatus.CONFLICT, "图片已被其他管理员修改，请重新加载");
        if (!"choice".equals(row.get("question_type"))) throw error(HttpStatus.BAD_REQUEST, "仅支持选择题图片");
        Set<String> seen = new HashSet<>();
        List<QuestionImage> questionImages = resolve(id, "question", body.get("questionImages"), seen);
        List<QuestionImage> analysisImages = resolve(id, "analysis", body.get("analysisImages"), seen);
        String questionText = (String) row.get("question_text");
        if ((questionText == null || questionText.isBlank()) && questionImages.isEmpty())
            throw error(HttpStatus.BAD_REQUEST, "题目文字和题目图片不能同时为空");
        try {
            jdbc.update("UPDATE questions SET question_images=?, analysis_images=?, media_version=media_version+1 WHERE id=?",
                    json.writeValueAsString(questionImages), json.writeValueAsString(analysisImages), id);
        } catch (Exception ex) { throw error(HttpStatus.INTERNAL_SERVER_ERROR, "保存图片失败"); }
        return get(id);
    }

    private List<QuestionImage> resolve(long id, String usage, JsonNode nodes, Set<String> seen) {
        if (nodes.size() > 9) throw error(HttpStatus.BAD_REQUEST, "每个区域最多 9 张图片");
        List<QuestionImage> result = new ArrayList<>();
        for (JsonNode node : nodes) {
            if (!node.isObject() || !node.hasNonNull("assetId") || !node.path("assetId").isTextual()
                    || (node.has("alt") && !node.path("alt").isTextual()))
                throw error(HttpStatus.BAD_REQUEST, "图片参数无效");
            for (java.util.Iterator<String> fields = node.fieldNames(); fields.hasNext(); ) {
                String field = fields.next();
                if (!"assetId".equals(field) && !"alt".equals(field))
                    throw error(HttpStatus.BAD_REQUEST, "图片只能提供 assetId 和 alt");
            }
            String assetId = node.get("assetId").asText();
            if (!seen.add(assetId)) throw error(HttpStatus.BAD_REQUEST, "图片不能重复绑定");
            String alt = node.path("alt").asText("").trim();
            if (alt.length() > 200) throw error(HttpStatus.BAD_REQUEST, "图片说明不能超过 200 字");
            List<Map<String, Object>> assets = jdbc.queryForList(
                    "SELECT * FROM question_image_assets WHERE id=? AND question_id=? AND usage_type=? AND status='ready'",
                    assetId, id, usage);
            if (assets.isEmpty()) throw error(HttpStatus.BAD_REQUEST, "图片资产无效或尚未上传成功");
            Map<String, Object> asset = assets.get(0);
            QuestionImage image = new QuestionImage();
            image.setAssetId(assetId); image.setObjectKey((String) asset.get("object_key"));
            image.setContentType((String) asset.get("content_type"));
            image.setWidth(((Number) asset.get("width")).intValue());
            image.setHeight(((Number) asset.get("height")).intValue());
            image.setSizeBytes(((Number) asset.get("size_bytes")).longValue());
            image.setAlt(alt);
            result.add(image);
        }
        return result;
    }

    private List<Map<String, Object>> previews(List<QuestionImage> images) {
        if (images == null) return List.of();
        return images.stream().map(this::preview).toList();
    }
    private Map<String, Object> preview(QuestionImage image) {
        Map<String, Object> result = new HashMap<>();
        result.put("assetId", image.getAssetId());
        result.put("url", publicBase.replaceAll("/+$", "") + "/" + image.getObjectKey());
        result.put("width", image.getWidth()); result.put("height", image.getHeight());
        result.put("alt", image.getAlt());
        return result;
    }
    private boolean configured() {
        return accessKey != null && !accessKey.isBlank() && secretKey != null && !secretKey.isBlank()
                && prefix != null && prefix.equals("learning/questions/")
                && bucket.equals("mini-program-nephew") && publicBase.startsWith("https://");
    }
    private ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }

    private BufferedImage orient(BufferedImage source, int orientation, boolean jpeg) {
        int w = source.getWidth(), h = source.getHeight();
        boolean swapped = orientation >= 5 && orientation <= 8;
        BufferedImage output = new BufferedImage(swapped ? h : w, swapped ? w : h,
                jpeg ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = output.createGraphics();
        switch (orientation) {
            case 2 -> { graphics.translate(w, 0); graphics.scale(-1, 1); }
            case 3 -> { graphics.translate(w, h); graphics.rotate(Math.PI); }
            case 4 -> { graphics.translate(0, h); graphics.scale(1, -1); }
            case 5 -> { graphics.rotate(Math.PI / 2); graphics.scale(1, -1); }
            case 6 -> { graphics.translate(h, 0); graphics.rotate(Math.PI / 2); }
            case 7 -> { graphics.translate(h, w); graphics.rotate(Math.PI / 2); graphics.scale(-1, 1); }
            case 8 -> { graphics.translate(0, w); graphics.rotate(-Math.PI / 2); }
            default -> { }
        }
        graphics.drawImage(source, 0, 0, null);
        graphics.dispose();
        return output;
    }
}
