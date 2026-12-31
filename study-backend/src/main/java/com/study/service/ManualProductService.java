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
import com.study.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service @RequiredArgsConstructor
public class ManualProductService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    @Value("${product.storage.bucket:mini-program-nephew}") private String bucket;
    @Value("${product.storage.region:cn-north-1}") private String region;
    @Value("${product.storage.endpoint:https://s3.cn-north-1.jdcloud-oss.com}") private String endpoint;
    @Value("${product.public-base-url:https://mini-program-nephew.s3.cn-north-1.jdcloud-oss.com}") private String publicBase;
    @Value("${product.storage.access-key-id:}") private String accessKey;
    @Value("${product.storage.secret-access-key:}") private String secretKey;

    public List<Map<String, Object>> list() {
        return jdbc.queryForList("SELECT id,name,description,points_required AS points,images,stock,is_active AS active,sort_order AS sortOrder "
                + "FROM gifts WHERE has_skus=FALSE OR has_skus IS NULL ORDER BY id DESC LIMIT 200").stream().map(row -> {
            Object raw = row.get("images");
            try {
                row.put("images", raw == null ? List.of() : json.readValue(raw instanceof byte[] ? (byte[]) raw : raw.toString().getBytes(StandardCharsets.UTF_8), List.class));
            } catch (Exception ex) { row.put("images", List.of()); }
            return row;
        }).toList();
    }

    @Transactional
    public Map<String, Object> save(Long id, JsonNode body) {
        String name = body.path("name").asText("").trim();
        if (name.isEmpty() || name.length() > 100) throw new BusinessException("商品名称须为 1～100 字");
        String description = body.path("description").asText("").trim();
        if (description.length() > 20000) throw new BusinessException("商品描述过长");
        if (!body.path("stock").isIntegralNumber() || !body.path("stock").canConvertToInt()) throw new BusinessException("库存须为整数");
        int stock = body.path("stock").asInt();
        if (stock < 0 || stock > 100000) throw new BusinessException("库存须为 0～100000");
        if (!body.path("sortOrder").isIntegralNumber() || !body.path("sortOrder").canConvertToInt()) throw new BusinessException("排序须为整数");
        int sortOrder = body.path("sortOrder").asInt();
        if (sortOrder < -100000 || sortOrder > 100000) throw new BusinessException("排序超出范围");
        if (!body.path("active").isBoolean()) throw new BusinessException("上架状态无效");
        boolean active = body.path("active").asBoolean();
        JsonNode imageNodes = body.path("images");
        if (!imageNodes.isArray() || imageNodes.isEmpty() || imageNodes.size() > 10)
            throw new BusinessException("请上传 1～10 张商品图片");
        List<String> images = new ArrayList<>();
        imageNodes.forEach(node -> images.add(validImageUrl(node.asText(""))));
        if (images.stream().distinct().count() != images.size()) throw new BusinessException("商品图片不能重复");
        Integer points = pricePoints(body.path("priceYuan"), id == null);
        try {
            String imageJson = json.writeValueAsString(images);
            if (id == null) {
                jdbc.update("INSERT INTO gifts(name,description,points_required,gift_type,images,stock,is_active,sort_order,has_skus) "
                        + "VALUES (?,?,?,'physical',?,?,?,?,FALSE)", name, description, points, imageJson, stock, active, sortOrder);
                id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            } else {
                int changed = points == null
                        ? jdbc.update("UPDATE gifts SET name=?,description=?,images=?,stock=?,is_active=?,sort_order=? WHERE id=? AND (has_skus=FALSE OR has_skus IS NULL)",
                            name, description, imageJson, stock, active, sortOrder, id)
                        : jdbc.update("UPDATE gifts SET name=?,description=?,points_required=?,images=?,stock=?,is_active=?,sort_order=? WHERE id=? AND (has_skus=FALSE OR has_skus IS NULL)",
                            name, description, points, imageJson, stock, active, sortOrder, id);
                if (changed != 1) throw new BusinessException("普通商品不存在");
            }
            return Map.of("id", id, "points", points == null
                    ? jdbc.queryForObject("SELECT points_required FROM gifts WHERE id=?", Integer.class, id) : points);
        } catch (BusinessException ex) { throw ex; }
        catch (Exception ex) { throw new BusinessException("保存商品失败"); }
    }

    static Integer pricePoints(JsonNode value, boolean required) {
        String input = value.isMissingNode() || value.isNull() ? "" : value.asText("").trim();
        if (input.isEmpty()) {
            if (required) throw new BusinessException("请输入人民币价格");
            return null;
        }
        if (!input.matches("\\d{1,7}(\\.\\d{1,2})?")) throw new BusinessException("价格须为正数，最多两位小数");
        BigDecimal yuan = new BigDecimal(input);
        if (yuan.signum() <= 0 || yuan.compareTo(new BigDecimal("1000000")) > 0)
            throw new BusinessException("价格须大于 0 且不超过 1000000 元");
        return yuan.multiply(new BigDecimal("1.5")).setScale(0, RoundingMode.CEILING).intValueExact();
    }

    private String validImageUrl(String value) {
        try {
            URI base = URI.create(publicBase.replaceAll("/+$", ""));
            URI url = URI.create(value);
            if (!"https".equals(url.getScheme()) || !url.getAuthority().equals(base.getAuthority())
                    || !url.getPath().matches("/mall/products/[a-f0-9-]{36}\\.(jpg|png)")
                    || url.getQuery() != null || url.getFragment() != null)
                throw new IllegalArgumentException();
            return value;
        } catch (Exception ex) { throw new BusinessException("图片须由本页上传至自有 OSS"); }
    }

    public Map<String, String> upload(MultipartFile file) {
        if (accessKey.isBlank() || secretKey.isBlank() || bucket.isBlank())
            throw new BusinessException("商品 OSS 上传凭据未配置");
        if (file == null || file.isEmpty() || file.getSize() > 10L * 1024 * 1024)
            throw new BusinessException("请选择不超过 10 MiB 的图片");
        byte[] raw;
        try { raw = file.getBytes(); } catch (Exception ex) { throw new BusinessException("图片读取失败"); }
        boolean jpeg = raw.length > 3 && (raw[0] & 255) == 255 && (raw[1] & 255) == 216 && (raw[2] & 255) == 255;
        boolean png = raw.length > 8 && (raw[0] & 255) == 137 && raw[1] == 80 && raw[2] == 78 && raw[3] == 71;
        if (!jpeg && !png) throw new BusinessException("仅支持 JPEG 或 PNG 图片");
        BufferedImage decoded;
        try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(raw))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IllegalArgumentException();
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream);
                if (!(jpeg && reader.getFormatName().equalsIgnoreCase("JPEG"))
                        && !(png && reader.getFormatName().equalsIgnoreCase("PNG"))) throw new IllegalArgumentException();
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w < 1 || h < 1 || w > 10000 || h > 10000 || (long) w * h > 20_000_000L)
                    throw new IllegalArgumentException();
                decoded = reader.read(0);
            } finally { reader.dispose(); }
        } catch (Exception ex) { throw new BusinessException("图片格式或尺寸无效"); }
        if (decoded == null) throw new BusinessException("图片无法解码");
        int orientation = 1;
        if (jpeg) try {
            ExifIFD0Directory exif = ImageMetadataReader.readMetadata(new ByteArrayInputStream(raw)).getFirstDirectoryOfType(ExifIFD0Directory.class);
            if (exif != null && exif.containsTag(ExifIFD0Directory.TAG_ORIENTATION)) orientation = exif.getInt(ExifIFD0Directory.TAG_ORIENTATION);
        } catch (Exception ignored) { }
        BufferedImage normalized = orient(decoded, orientation, jpeg);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(normalized, jpeg ? "jpg" : "png", out)) throw new IllegalArgumentException();
        } catch (Exception ex) { throw new BusinessException("图片处理失败"); }
        byte[] bytes = out.toByteArray();
        if (bytes.length > 10L * 1024 * 1024) throw new BusinessException("处理后图片超过 10 MiB");
        String key = "mall/products/" + UUID.randomUUID() + (jpeg ? ".jpg" : ".png");
        String type = jpeg ? "image/jpeg" : "image/png";
        AmazonS3 s3 = null;
        try {
            s3 = AmazonS3ClientBuilder.standard().withEndpointConfiguration(new EndpointConfiguration(endpoint, region))
                    .withCredentials(new AWSStaticCredentialsProvider(new BasicAWSCredentials(accessKey, secretKey)))
                    .build();
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentType(type); metadata.setContentLength(bytes.length);
            s3.putObject(bucket, key, new ByteArrayInputStream(bytes), metadata);
            if (s3.getObjectMetadata(bucket, key).getContentLength() != bytes.length) throw new IllegalStateException();
        } catch (Exception ex) { throw new BusinessException("上传京东云 OSS 失败，请检查凭据和 Bucket 权限"); }
        finally { if (s3 != null) s3.shutdown(); }
        return Map.of("url", publicBase.replaceAll("/+$", "") + "/" + key);
    }

    private BufferedImage orient(BufferedImage source, int orientation, boolean jpeg) {
        int w = source.getWidth(), h = source.getHeight();
        boolean swap = orientation >= 5 && orientation <= 8;
        BufferedImage output = new BufferedImage(swap ? h : w, swap ? w : h,
                jpeg ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = output.createGraphics();
        switch (orientation) {
            case 2 -> { g.translate(w, 0); g.scale(-1, 1); }
            case 3 -> { g.translate(w, h); g.rotate(Math.PI); }
            case 4 -> { g.translate(0, h); g.scale(1, -1); }
            case 5 -> { g.rotate(Math.PI / 2); g.scale(1, -1); }
            case 6 -> { g.translate(h, 0); g.rotate(Math.PI / 2); }
            case 7 -> { g.translate(h, w); g.rotate(Math.PI / 2); g.scale(-1, 1); }
            case 8 -> { g.translate(0, w); g.rotate(-Math.PI / 2); }
            default -> { }
        }
        g.drawImage(source, 0, 0, null); g.dispose();
        return output;
    }
}
