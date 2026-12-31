package com.study.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.study.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.net.URI;
import java.util.*;

@Service @RequiredArgsConstructor
public class ProductImportService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    @Value("${product.public-base-url:}") private String publicBaseUrl;

    public static int points(long fen) {
        if (fen <= 0 || fen > 100_000_000L) throw new BusinessException("计价金额须为 1～100000000 分");
        return Math.toIntExact((fen * 3 + 199) / 200);
    }
    private String json(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (Exception e) { throw new BusinessException("商品数据格式错误"); }
    }
    private JsonNode parse(String value) {
        try { return mapper.readTree(value); }
        catch (Exception e) { throw new BusinessException("商品数据格式错误"); }
    }
    private String required(JsonNode n, String key, int max) {
        String value = n.path(key).asText("").trim();
        if (value.isEmpty() || value.length() > max) throw new BusinessException(key + " 缺失或过长");
        return value;
    }
    private String image(JsonNode n) {
        String value = n.asText();
        if (!value.startsWith(publicBaseUrl.replaceAll("/+$", "") + "/mall/products/") ||
                !value.startsWith("https://") || value.contains(".."))
            throw new BusinessException("图片必须先转存到自有 OSS 的 mall/products/ 目录");
        return value;
    }
    private List<String> images(JsonNode n, int min, int max) {
        if (!n.isArray() || n.size() < min || n.size() > max) throw new BusinessException("图片数量不符合要求");
        List<String> result = new ArrayList<>(); n.forEach(v -> result.add(image(v))); return result;
    }
    public List<Map<String,Object>> drafts() {
        return jdbc.queryForList("SELECT id,source_id,version,published_version,gift_id,updated_at FROM product_drafts ORDER BY id DESC LIMIT 200");
    }
    public List<Map<String,Object>> products() {
        return jdbc.queryForList("SELECT g.id,g.name,g.category,g.points_required AS pointsRequired,g.stock,g.is_active AS active,g.verified_at AS verifiedAt,p.id AS draftId " +
                "FROM gifts g LEFT JOIN product_drafts p ON p.gift_id=g.id WHERE g.has_skus=TRUE ORDER BY g.id DESC LIMIT 200");
    }
    public Map<String,Object> draft(long id) {
        var rows = jdbc.queryForList("SELECT * FROM product_drafts WHERE id=?", id);
        if (rows.isEmpty()) throw new BusinessException("草稿不存在");
        var row = rows.get(0); row.put("content",parse((String)row.remove("content_json"))); return row;
    }
    @Transactional
    public Map<String,Object> save(JsonNode content, Integer version) {
        String sourceId = required(content,"sourceId",100);
        if (!sourceId.matches("[0-9]+")) throw new BusinessException("需要稳定的拼多多商品 ID");
        String data = json(content);
        if (data.length() > 1_000_000) throw new BusinessException("商品数据过大");
        if (version == null)
            jdbc.update("INSERT IGNORE INTO product_drafts(source_id,content_json) VALUES (?,?)",sourceId,data);
        var rows = jdbc.queryForList("SELECT * FROM product_drafts WHERE source_id=? FOR UPDATE",sourceId);
        if (rows.isEmpty()) throw new BusinessException("草稿不存在，请重新加载");
        var row = rows.get(0);
        // Source refresh never silently overwrites an operator's edited draft.
        if (version != null) {
            if (row.get("gift_id") != null) throw new BusinessException("已发布商品请使用规格维护功能");
            if (((Number)row.get("version")).intValue() != version) throw new BusinessException("草稿版本冲突，请重新加载");
            jdbc.update("UPDATE product_drafts SET content_json=?,version=version+1 WHERE id=?",data,row.get("id"));
        }
        return draft(((Number)row.get("id")).longValue());
    }
    @Transactional
    public Map<String,Object> update(long id, JsonNode content, int version) {
        String sourceId = required(content,"sourceId",100);
        String data = json(content);
        if (data.length() > 1_000_000) throw new BusinessException("商品数据过大");
        var rows = jdbc.queryForList("SELECT source_id,version,gift_id FROM product_drafts WHERE id=? FOR UPDATE",id);
        if (rows.isEmpty()) throw new BusinessException("草稿不存在");
        var row = rows.get(0);
        if (!sourceId.equals(row.get("source_id"))) throw new BusinessException("来源商品 ID 不能修改");
        if (row.get("gift_id") != null) throw new BusinessException("已发布商品请使用规格维护功能");
        if (((Number)row.get("version")).intValue() != version) throw new BusinessException("草稿版本冲突，请重新加载");
        jdbc.update("UPDATE product_drafts SET content_json=?,version=version+1 WHERE id=?",data,id);
        return draft(id);
    }
    @Transactional
    public Map<String,Object> publish(long id, int version) {
        var rows = jdbc.queryForList("SELECT * FROM product_drafts WHERE id=? FOR UPDATE",id);
        if (rows.isEmpty()) throw new BusinessException("草稿不存在");
        var row = rows.get(0);
        if (((Number)row.get("version")).intValue()!=version) throw new BusinessException("草稿版本冲突");
        if (Objects.equals(row.get("published_version"),version)) return Map.of("giftId",row.get("gift_id"));
        // Existing products require explicit stock management, never reset stock on re-import.
        if (row.get("gift_id") != null) throw new BusinessException("已发布商品不能重复发布；请下架后人工维护，避免重置库存");
        JsonNode c=parse((String)row.get("content_json"));
        String name=required(c,"name",100), description=required(c,"description",20000), category=required(c,"category",50);
        required(c,"rightsEvidence",500);
        if (!c.path("purchaseConfirmed").asBoolean() || !c.path("shippingConfirmed").asBoolean())
            throw new BusinessException("请确认采购价格和运费");
        if (category.contains("古币") && !Set.of("replica","authentic-reviewed").contains(c.path("coinType").asText()))
            throw new BusinessException("古币须明确为仿制品或已人工核验的真品");
        List<String> main=images(c.path("images"),1,10), detail=images(c.path("detailImages"),0,30);
        JsonNode skus=c.path("skus");
        if (!skus.isArray() || skus.isEmpty() || skus.size()>100 || !c.path("skuComplete").asBoolean())
            throw new BusinessException("需要完整且已核验的 SKU");
        int minimum=Integer.MAX_VALUE, total=0; Set<String> keys=new HashSet<>();
        for (JsonNode s:skus) {
            if (!keys.add(required(s,"sourceSkuId",100))) throw new BusinessException("SKU 标识重复");
            required(s,"name",255);
            if ((!s.path("basePriceFen").isIntegralNumber() || !s.path("basePriceFen").canConvertToLong()) || (!s.path("stock").isIntegralNumber() || !s.path("stock").canConvertToLong())) throw new BusinessException("价格和库存须为整数");
            int price=points(s.path("basePriceFen").asLong());
            long stock=s.path("stock").asLong(); if(stock<0 || stock>100000) throw new BusinessException("库存应为 0～100000");
            total+= (int)stock; if(stock>0)minimum=Math.min(minimum,price);
            if(s.hasNonNull("image") && !s.path("image").asText().isBlank())image(s.path("image"));
        }
        if(total==0)throw new BusinessException("至少一个 SKU 须有可履约库存");
        jdbc.update("INSERT INTO gifts(name,description,points_required,gift_type,images,stock,is_active,sort_order,has_skus,category,detail_images,verified_at) VALUES (?,?,?,'physical',?,?,TRUE,0,TRUE,?,?,CURRENT_TIMESTAMP)",
                name,description,minimum,json(main),total,category,json(detail));
        Long giftId=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        for(JsonNode s:skus)jdbc.update("INSERT INTO gift_skus(gift_id,source_sku_id,spec_name,image_url,base_price_fen,points_required,stock) VALUES (?,?,?,?,?,?,?)",
                giftId,s.path("sourceSkuId").asText(),s.path("name").asText(),s.path("image").asText(main.get(0)),s.path("basePriceFen").asLong(),points(s.path("basePriceFen").asLong()),s.path("stock").asInt());
        jdbc.update("UPDATE product_drafts SET gift_id=?,published_version=? WHERE id=?",giftId,version,id);
        return Map.of("giftId",giftId);
    }
    public Map<String,Object> detail(long id) {
        var rows=jdbc.queryForList("SELECT id,name,description,images,detail_images AS detailImages,category,has_skus AS hasSkus,is_active AS active,verified_at FROM gifts WHERE id=?",id);
        if(rows.isEmpty())throw new BusinessException("商品不存在");
        var row=rows.get(0);
        for(String k:List.of("images","detailImages")) {
            Object v=row.get(k); row.put(k,v==null?List.of():parse(v instanceof byte[]?new String((byte[])v,java.nio.charset.StandardCharsets.UTF_8):v.toString()));
        }
        Object verified=row.remove("verified_at");
        boolean available=Boolean.TRUE.equals(row.get("active")) || Integer.valueOf(1).equals(row.get("active"));
        boolean skuProduct=Boolean.TRUE.equals(row.get("hasSkus")) || Integer.valueOf(1).equals(row.get("hasSkus"));
        if(skuProduct && (!(verified instanceof java.sql.Timestamp) || ((java.sql.Timestamp)verified).toInstant().isBefore(java.time.Instant.now().minusSeconds(172800))))available=false;
        row.put("available",available);
        row.put("skus",jdbc.queryForList("SELECT id,spec_name AS name,image_url AS image,points_required AS points,stock,version FROM gift_skus WHERE gift_id=? AND is_active=TRUE ORDER BY id",id));
        return row;
    }
    public void deactivate(long id) {
        if (jdbc.queryForList("SELECT id FROM gifts WHERE id=? AND has_skus=TRUE", id).isEmpty())
            throw new BusinessException("商品不存在");
        jdbc.update("UPDATE gifts SET is_active=FALSE WHERE id=?",id);
    }
    @Transactional
    public void activate(long id) {
        var rows = jdbc.queryForList("SELECT stock,verified_at FROM gifts WHERE id=? AND has_skus=TRUE FOR UPDATE", id);
        if (rows.isEmpty()) throw new BusinessException("商品不存在");
        var gift = rows.get(0);
        if (((Number)gift.get("stock")).intValue() < 1)
            throw new BusinessException("请先补充可履约库存");
        Object verified = gift.get("verified_at");
        if (!(verified instanceof java.sql.Timestamp) || ((java.sql.Timestamp)verified).toInstant().isBefore(java.time.Instant.now().minusSeconds(172800)))
            throw new BusinessException("请先重新核验采购价格和运费");
        jdbc.update("UPDATE gifts SET is_active=TRUE WHERE id=?", id);
    }
    @Transactional
    public Map<String,Object> updatePublishedContent(long giftId, JsonNode content, int version) {
        var gifts = jdbc.queryForList("SELECT id FROM gifts WHERE id=? AND has_skus=TRUE FOR UPDATE", giftId);
        if (gifts.isEmpty()) throw new BusinessException("商品不存在");
        var drafts = jdbc.queryForList("SELECT id,source_id,version,content_json FROM product_drafts WHERE gift_id=? FOR UPDATE", giftId);
        if (drafts.isEmpty()) throw new BusinessException("商品草稿不存在");
        var draft = drafts.get(0);
        if (!required(content,"sourceId",100).equals(draft.get("source_id"))) throw new BusinessException("来源商品 ID 不能修改");
        if (((Number)draft.get("version")).intValue()!=version) throw new BusinessException("草稿版本冲突，请重新加载");
        String name=required(content,"name",100), description=required(content,"description",20000), category=required(content,"category",50);
        required(content,"rightsEvidence",500);
        if (category.contains("古币") && !Set.of("replica","authentic-reviewed").contains(content.path("coinType").asText()))
            throw new BusinessException("古币须明确为仿制品或已人工核验的真品");
        List<String> main=images(content.path("images"),1,10), detail=images(content.path("detailImages"),0,30);
        JsonNode original=parse((String)draft.get("content_json"));
        if (!(original instanceof ObjectNode)) throw new BusinessException("商品草稿格式错误");
        ObjectNode updated=((ObjectNode)original).deepCopy();
        for (String field : List.of("name","description","category","rightsEvidence","coinType","images","detailImages"))
            updated.set(field,content.path(field));
        String data=json(updated);
        if (data.length()>1_000_000) throw new BusinessException("商品数据过大");
        jdbc.update("UPDATE gifts SET name=?,description=?,category=?,images=?,detail_images=? WHERE id=?",
                name,description,category,json(main),json(detail),giftId);
        jdbc.update("UPDATE product_drafts SET content_json=?,version=version+1,published_version=version+1 WHERE id=?",data,draft.get("id"));
        return draft(((Number)draft.get("id")).longValue());
    }
    public List<Map<String,Object>> maintainedSkus(long id) {
        return jdbc.queryForList("SELECT id,source_sku_id AS sourceSkuId,spec_name AS name,base_price_fen AS basePriceFen,image_url AS image,stock,version FROM gift_skus WHERE gift_id=? AND is_active=TRUE ORDER BY id",id);
    }
    @Transactional
    public void maintain(long id,JsonNode body) {
        jdbc.queryForMap("SELECT id FROM gifts WHERE id=? AND has_skus=TRUE FOR UPDATE",id);
        if(!body.path("purchaseConfirmed").asBoolean() || !body.path("shippingConfirmed").asBoolean())throw new BusinessException("请重新核验采购价格及运费");
        var rows=jdbc.queryForList("SELECT * FROM gift_skus WHERE gift_id=? AND is_active=TRUE ORDER BY id FOR UPDATE",id);
        JsonNode input=body.path("skus");
        if(!input.isArray() || input.size()!=rows.size())throw new BusinessException("请加载全部规格后维护");
        Set<Long> seen=new HashSet<>();int total=0,minimum=Integer.MAX_VALUE;
        for(JsonNode s:input) {
            long skuId=s.path("id").asLong(-1);
            if(!seen.add(skuId))throw new BusinessException("重复规格");
            var row=rows.stream().filter(r->((Number)r.get("id")).longValue()==skuId).findFirst().orElseThrow(()->new BusinessException("规格不存在"));
            if(s.path("version").asInt(-1)!=((Number)row.get("version")).intValue() || s.path("expectedStock").asInt(-1)!=((Number)row.get("stock")).intValue())throw new BusinessException("价格或库存已变化，请重新加载后维护");
            if(!s.path("basePriceFen").isIntegralNumber() || !s.path("basePriceFen").canConvertToLong() || !s.path("stock").isIntegralNumber() || !s.path("stock").canConvertToInt())throw new BusinessException("价格及库存必须为整数");
            int price=points(s.path("basePriceFen").asLong()),stock=s.path("stock").asInt();
            if(stock<0 || stock>100000)throw new BusinessException("库存应为 0～100000");
            jdbc.update("UPDATE gift_skus SET base_price_fen=?,points_required=?,stock=?,version=version+1 WHERE id=?",s.path("basePriceFen").asLong(),price,stock,skuId);
            total+=stock;if(stock>0)minimum=Math.min(minimum,price);
        }
        jdbc.update("UPDATE gifts SET stock=?,points_required=COALESCE(?,points_required),verified_at=CURRENT_TIMESTAMP WHERE id=?",total,total==0?null:minimum,id);
    }
}
