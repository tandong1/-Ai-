package com.study.service;

import com.study.common.BusinessException;
import com.study.dto.GiftExchangeDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.util.*;

@Service @RequiredArgsConstructor
public class GiftExchangeService {
 private final JdbcTemplate jdbc;
 @Value("${exchange.encryption-key:}") private String encryptionKey;
 private String requestHash(GiftExchangeDTO d) {
  try {
   String payload = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(d);
   return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
  } catch(Exception e) { throw new BusinessException("请求格式错误"); }
 }
 private String text(String s) { return s == null ? "" : s.trim(); }
 private void required(String s, String name) {
  if (text(s).isEmpty()) throw new BusinessException("请填写" + name);
 }
 private String encrypt(String password) {
  if (text(password).isEmpty()) return null;
  try {
   byte[] key = Base64.getDecoder().decode(encryptionKey);
   if (key.length != 32) throw new IllegalArgumentException();
   byte[] iv = new byte[12]; new SecureRandom().nextBytes(iv);
   Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
   cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
   return Base64.getEncoder().encodeToString(iv) + ":" + Base64.getEncoder().encodeToString(cipher.doFinal(password.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
  } catch (Exception e) { throw new BusinessException("虚拟商品密码存储尚未配置，请联系管理员"); }
 }
 @Transactional(rollbackFor=Exception.class)
 public Map<String,Object> exchange(Long userId, GiftExchangeDTO d) {
  List<Integer> balances = jdbc.query("SELECT total_points FROM users WHERE id=? FOR UPDATE", (rs,n)->rs.getInt(1), userId);
  if (balances.isEmpty()) throw new BusinessException("用户不存在");
  List<Long> previous = jdbc.queryForList("SELECT id FROM exchange_records WHERE user_id=? AND request_id=?", Long.class,userId,d.requestId);
  if (!previous.isEmpty()) {
   String hash=jdbc.queryForObject("SELECT request_payload_hash FROM exchange_records WHERE id=?",String.class,previous.get(0));
   if(hash!=null && !hash.equals(requestHash(d)))throw new BusinessException("同一请求标识不能用于不同兑换内容");
   return Map.of("id",previous.get(0),"totalPoints",balances.get(0));
  }
  List<Map<String,Object>> gifts = jdbc.queryForList("SELECT * FROM gifts WHERE id=? FOR UPDATE",d.giftId);
  if (gifts.isEmpty()) throw new BusinessException("礼物不存在");
  Object active = gifts.get(0).get("is_active");
  if (!Boolean.TRUE.equals(active) && !(active instanceof Number && ((Number) active).intValue() == 1)) {
   throw new BusinessException("礼物已下架");
  }
  Map<String,Object> gift = gifts.get(0);
  int cost=((Number)gift.get("points_required")).intValue(), stock=((Number)gift.get("stock")).intValue();
  boolean skuProduct=Boolean.TRUE.equals(gift.get("has_skus")) || Integer.valueOf(1).equals(gift.get("has_skus"));
  Map<String,Object> sku=null;
  if(skuProduct) {
   if(d.skuId==null)throw new BusinessException("请更新小程序后选择规格");
   Object verified=gift.get("verified_at");
   if(!(verified instanceof java.sql.Timestamp) || ((java.sql.Timestamp)verified).toInstant().isBefore(java.time.Instant.now().minusSeconds(172800)))
    throw new BusinessException("商品采购信息待核验，暂不可兑换");
   var skuRows=jdbc.queryForList("SELECT * FROM gift_skus WHERE id=? AND gift_id=? AND is_active=TRUE FOR UPDATE",d.skuId,d.giftId);
   if(skuRows.isEmpty())throw new BusinessException("规格已失效");
   sku=skuRows.get(0);cost=((Number)sku.get("points_required")).intValue();stock=((Number)sku.get("stock")).intValue();
   if(d.expectedPoints==null || d.expectedPoints!=cost || d.priceVersion==null || d.priceVersion!=((Number)sku.get("version")).intValue())
    throw new BusinessException("价格已变化，请重新选择规格并确认");
   if(stock<1)throw new BusinessException("库存不足");
  } else if(d.skuId!=null)throw new BusinessException("商品不支持此规格");
  else if(d.expectedPoints!=null && d.expectedPoints!=cost)throw new BusinessException("商品积分已变化，请重新打开商城确认");
  if (cost<1) throw new BusinessException("礼物积分配置有误");
  if (stock==0 || stock < -1) throw new BusinessException("库存不足");
  if (balances.get(0)<cost) throw new BusinessException("积分不足");
  String type=String.valueOf(gift.get("gift_type"));
  if ("physical".equals(type)) { required(d.recipient,"收货人"); required(d.phone,"联系电话"); required(d.address,"收货地址"); }
  else if ("virtual".equals(type)) { required(d.account,"账号"); required(d.gameName,"游戏名或平台名"); }
  else throw new BusinessException("礼物类型配置有误");
  String secret="virtual".equals(type)?encrypt(d.password):null;
  jdbc.update("INSERT INTO exchange_records (user_id,gift_id,gift_name,points_cost,status,request_id,gift_type,recipient,contact_info,delivery_address,account,password_encrypted,game_region,game_name,remark) VALUES (?,?,?,?,'pending',?,?,?,?,?,?,?,?,?,?)",
   userId,d.giftId,gift.get("name"),cost,d.requestId,type,"physical".equals(type)?text(d.recipient):null,"physical".equals(type)?text(d.phone):null,"physical".equals(type)?text(d.address):null,"virtual".equals(type)?text(d.account):null,secret,"virtual".equals(type)?text(d.region):null,"virtual".equals(type)?text(d.gameName):null,text(d.remark));
  Long id=jdbc.queryForObject("SELECT id FROM exchange_records WHERE user_id=? AND request_id=?",Long.class,userId,d.requestId);
  jdbc.update("UPDATE exchange_records SET sku_id=?,sku_snapshot=?,product_snapshot=?,request_payload_hash=? WHERE id=?",
   skuProduct?d.skuId:null,skuProduct?sku.get("spec_name"):null,
   String.valueOf(gift.get("name"))+" | "+(skuProduct?sku.get("spec_name"):"")+" | "+cost+"积分"+(skuProduct?" | 基数分="+sku.get("base_price_fen"):""),requestHash(d),id);
  int balance=balances.get(0)-cost;
  jdbc.update("UPDATE users SET total_points=?,updated_at=NOW() WHERE id=?",balance,userId);
  if(skuProduct) {
   jdbc.update("UPDATE gift_skus SET stock=stock-1 WHERE id=?",d.skuId);
   jdbc.update("UPDATE gifts SET stock=(SELECT COALESCE(SUM(stock),0) FROM gift_skus WHERE gift_id=? AND is_active=TRUE) WHERE id=?",d.giftId,d.giftId);
   Integer minimum=jdbc.queryForObject("SELECT MIN(points_required) FROM gift_skus WHERE gift_id=? AND is_active=TRUE AND stock>0",Integer.class,d.giftId);
   if(minimum!=null)jdbc.update("UPDATE gifts SET points_required=? WHERE id=?",minimum,d.giftId);
  } else if(stock>0) jdbc.update("UPDATE gifts SET stock=stock-1 WHERE id=?",d.giftId);
  jdbc.update("INSERT INTO points_records (user_id,change_type,change_amount,source_type,source_id,description,balance_after) VALUES (?,'consume',?,'exchange',?,'兑换礼物',?)",userId,cost,id,balance);
  return Map.of("id",id,"totalPoints",balance);
 }
 public Map<String,Object> balance(Long userId) {
  return Map.of("totalPoints",jdbc.queryForObject("SELECT total_points FROM users WHERE id=?",Integer.class,userId));
 }
 public List<Map<String,Object>> records(Long userId) {
  return jdbc.queryForList("SELECT id,gift_name AS giftName,points_cost AS points,status,sku_snapshot AS skuName,tracking_company AS trackingCompany,tracking_no AS trackingNo,created_at AS time,gift_type AS giftType,recipient,contact_info AS phone,delivery_address AS address,account,game_region AS region,game_name AS gameName,remark FROM exchange_records WHERE user_id=? ORDER BY id DESC LIMIT 100",userId);
 }
}
