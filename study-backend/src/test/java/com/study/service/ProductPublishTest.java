package com.study.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.study.common.BusinessException;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import javax.sql.DataSource;
import static org.junit.jupiter.api.Assertions.*;

@SpringJUnitConfig(ProductPublishTest.Config.class)
class ProductPublishTest {
 @Configuration @EnableTransactionManagement static class Config {
  @Bean DataSource dataSource(){var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:publish;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");return ds;}
  @Bean JdbcTemplate jdbc(DataSource ds){return new JdbcTemplate(ds);}
  @Bean DataSourceTransactionManager transactionManager(DataSource ds){return new DataSourceTransactionManager(ds);}
  @Bean ObjectMapper mapper(){return new ObjectMapper();}
  @Bean ProductImportService service(JdbcTemplate jdbc,ObjectMapper mapper){return new ProductImportService(jdbc,mapper);}
 }
 @Autowired JdbcTemplate jdbc; @Autowired ObjectMapper mapper; @Autowired ProductImportService service;
 @BeforeEach void setup(){
  jdbc.execute("DROP ALL OBJECTS");
  jdbc.execute("CREATE TABLE product_drafts(id BIGINT AUTO_INCREMENT PRIMARY KEY,source_id VARCHAR(100) UNIQUE,content_json TEXT,version INT DEFAULT 1,published_version INT,gift_id BIGINT,updated_at TIMESTAMP)");
  jdbc.execute("CREATE TABLE gifts(id BIGINT AUTO_INCREMENT PRIMARY KEY,name VARCHAR(100),description TEXT,points_required INT,gift_type VARCHAR(20),images TEXT,stock INT,is_active BOOLEAN,sort_order INT,has_skus BOOLEAN,category VARCHAR(50),detail_images TEXT,verified_at TIMESTAMP)");
  jdbc.execute("CREATE TABLE gift_skus(id BIGINT AUTO_INCREMENT PRIMARY KEY,gift_id BIGINT,source_sku_id VARCHAR(100),spec_name VARCHAR(255),image_url TEXT,base_price_fen BIGINT,points_required INT,stock INT,is_active BOOLEAN DEFAULT TRUE,version INT DEFAULT 1,UNIQUE(gift_id,source_sku_id))");
  ReflectionTestUtils.setField(service,"publicBaseUrl","https://assets.example.com");
 }
 ObjectNode product() throws Exception {
  return (ObjectNode)mapper.readTree("""
   {"sourceId":"123","name":"铅笔","description":"书写铅笔","category":"文具","rightsEvidence":"测试素材授权",
    "images":["https://assets.example.com/mall/products/a.jpg"],"detailImages":[],"purchaseConfirmed":true,"shippingConfirmed":true,"skuComplete":true,
    "skus":[{"sourceSkuId":"red","name":"红色","basePriceFen":1990,"stock":2},{"sourceSkuId":"blue","name":"蓝色","basePriceFen":2990,"stock":1}]}
   """);
 }
 @Test void draftDedupPublishAndManualMaintenance() throws Exception {
  var p=product();var first=service.save(p,null);long id=((Number)first.get("id")).longValue();
  p.put("name","不会覆盖编辑的来源刷新");service.save(p,null);
  assertEquals("铅笔",((com.fasterxml.jackson.databind.JsonNode)service.draft(id).get("content")).path("name").asText());
  var published=service.publish(id,1);assertEquals(published,service.publish(id,1));
  long gift=((Number)published.get("giftId")).longValue();
  assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM gifts",Integer.class));
  assertEquals(30,jdbc.queryForObject("SELECT points_required FROM gifts",Integer.class));
  assertEquals(3,jdbc.queryForObject("SELECT stock FROM gifts",Integer.class));
  var input=mapper.createObjectNode().put("purchaseConfirmed",true).put("shippingConfirmed",true);
  var skus=input.putArray("skus");
  for(var row:service.maintainedSkus(gift))skus.addObject().put("id",((Number)row.get("id")).longValue()).put("version",1).put("expectedStock",((Number)row.get("stock")).intValue()).put("stock",5).put("basePriceFen",990);
  service.maintain(gift,input);
  assertEquals(15,jdbc.queryForObject("SELECT points_required FROM gifts",Integer.class));
  assertThrows(BusinessException.class,()->service.maintain(gift,input));
  assertEquals(10,jdbc.queryForObject("SELECT stock FROM gifts",Integer.class));
  assertEquals(true,service.detail(gift).get("available"));
 }
 @Test void blankPriceAndUncopiedImagesCannotPublish() throws Exception {
  var p=product();((ObjectNode)p.path("skus").get(0)).putNull("basePriceFen");
  long id=((Number)service.save(p,null).get("id")).longValue();
  assertThrows(BusinessException.class,()->service.publish(id,1));
  assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM gifts",Integer.class));
  p=product();p.putArray("images").add("https://img.pddpic.com/a.jpg");service.save(p,1);
  assertThrows(BusinessException.class,()->service.publish(id,2));
 }
}
