package com.study.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.study.common.BusinessException;
import com.study.dto.GiftExchangeDTO;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

@SpringJUnitConfig(ManualProductServiceTest.Config.class)
class ManualProductServiceTest {
    @Configuration @EnableTransactionManagement
    static class Config {
        @Bean DataSource dataSource() { var ds = new JdbcDataSource(); ds.setURL("jdbc:h2:mem:manual_products;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"); return ds; }
        @Bean JdbcTemplate jdbc(DataSource ds) { return new JdbcTemplate(ds); }
        @Bean DataSourceTransactionManager transactionManager(DataSource ds) { return new DataSourceTransactionManager(ds); }
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
        @Bean ManualProductService manual(JdbcTemplate jdbc, ObjectMapper mapper) { return new ManualProductService(jdbc, mapper); }
        @Bean GiftExchangeService exchange(JdbcTemplate jdbc) { return new GiftExchangeService(jdbc); }
        @Bean ProductOrderService orders(JdbcTemplate jdbc) { return new ProductOrderService(jdbc); }
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired ManualProductService manual;
    @Autowired GiftExchangeService exchange;
    @Autowired ProductOrderService orders;
    private static final String IMAGE = "https://mini-program-nephew.s3.cn-north-1.jdcloud-oss.com/mall/products/123e4567-e89b-12d3-a456-426614174000.jpg";

    @BeforeEach void setup() {
        jdbc.execute("DROP ALL OBJECTS");
        jdbc.execute("CREATE TABLE users(id BIGINT PRIMARY KEY,total_points INT,updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE gifts(id BIGINT AUTO_INCREMENT PRIMARY KEY,name VARCHAR(100),description TEXT,points_required INT,images VARCHAR(5000),stock INT,is_active BOOLEAN,gift_type VARCHAR(20),has_skus BOOLEAN DEFAULT FALSE,sort_order INT,created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.execute("CREATE TABLE exchange_records(id BIGINT AUTO_INCREMENT PRIMARY KEY,user_id BIGINT,gift_id BIGINT,gift_name VARCHAR(100),points_cost INT,status VARCHAR(20),request_id VARCHAR(64),gift_type VARCHAR(20),recipient VARCHAR(80),contact_info VARCHAR(255),delivery_address TEXT,account VARCHAR(120),password_encrypted TEXT,game_region VARCHAR(100),game_name VARCHAR(100),remark VARCHAR(500),sku_id BIGINT,sku_snapshot VARCHAR(255),product_snapshot TEXT,request_payload_hash VARCHAR(64),tracking_company VARCHAR(100),tracking_no VARCHAR(100),cancel_reason VARCHAR(500),completed_at TIMESTAMP,created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,UNIQUE(user_id,request_id))");
        jdbc.execute("CREATE TABLE points_records(user_id BIGINT,change_type VARCHAR(20),change_amount INT,source_type VARCHAR(30),source_id BIGINT,description VARCHAR(255),balance_after INT)");
        jdbc.update("INSERT INTO users VALUES(1,100,NULL)");
        ReflectionTestUtils.setField(manual, "publicBase", "https://mini-program-nephew.s3.cn-north-1.jdcloud-oss.com");
    }

    ObjectNode product(String price) {
        ObjectNode body = mapper.createObjectNode();
        body.put("name", "手工礼物"); body.put("description", "礼物描述"); body.put("priceYuan", price);
        body.put("stock", 2); body.put("sortOrder", 0); body.put("active", true);
        body.putArray("images").add(IMAGE);
        return body;
    }
    GiftExchangeDTO request(long id, String key) {
        var d = new GiftExchangeDTO(); d.giftId = id; d.requestId = key;
        d.recipient = "收货人"; d.phone = "13800000000"; d.address = "详细地址";
        return d;
    }

    @Test void manuallyCreatedGiftCanBeExchangedShippedAndDisplayed() {
        long id = ((Number) manual.save(null, product("19.90")).get("id")).longValue();
        assertEquals(30, jdbc.queryForObject("SELECT points_required FROM gifts WHERE id=?", Integer.class, id));
        assertEquals(IMAGE, ((List<?>) manual.list().get(0).get("images")).get(0));
        assertEquals(false, jdbc.queryForObject("SELECT has_skus FROM gifts WHERE id=?", Boolean.class, id));
        var result = exchange.exchange(1L, request(id, "order-1"));
        assertEquals(70, result.get("totalPoints"));
        long orderId = ((Number) result.get("id")).longValue();
        orders.transition(orderId, "ship", "快递公司", "12345", "");
        assertEquals("shipped", exchange.records(1L).get(0).get("status"));
        assertEquals("12345", orders.orders().get(0).get("tracking_no"));
        assertThrows(BusinessException.class, () -> orders.transition(orderId, "cancel", "", "", "已发货"));
    }

    @Test void refundRestoresBalanceAndStockOnlyOnce() {
        long id = ((Number) manual.save(null, product("10")).get("id")).longValue();
        long orderId = ((Number) exchange.exchange(1L, request(id, "order-2")).get("id")).longValue();
        orders.transition(orderId, "cancel", "", "", "无法发货");
        orders.transition(orderId, "cancel", "", "", "重复点击");
        assertEquals(100, jdbc.queryForObject("SELECT total_points FROM users WHERE id=1", Integer.class));
        assertEquals(2, jdbc.queryForObject("SELECT stock FROM gifts WHERE id=?", Integer.class, id));
        assertEquals("cancelled", exchange.records(1L).get(0).get("status"));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM points_records", Integer.class));
    }

    @Test void editsCanKeepOrChangePointsAndRejectForeignImages() {
        long id = ((Number) manual.save(null, product("1.01")).get("id")).longValue();
        assertEquals(2, jdbc.queryForObject("SELECT points_required FROM gifts WHERE id=?", Integer.class, id));
        manual.save(id, product(""));
        assertEquals(2, jdbc.queryForObject("SELECT points_required FROM gifts WHERE id=?", Integer.class, id));
        manual.save(id, product("2.01"));
        assertEquals(4, jdbc.queryForObject("SELECT points_required FROM gifts WHERE id=?", Integer.class, id));
        var stale = request(id, "stale-price"); stale.expectedPoints = 2;
        assertThrows(BusinessException.class, () -> exchange.exchange(1L, stale));
        assertEquals(100, jdbc.queryForObject("SELECT total_points FROM users WHERE id=1", Integer.class));
        var invalid = product("10"); invalid.putArray("images").add("https://example.com/other.jpg");
        assertThrows(BusinessException.class, () -> manual.save(null, invalid));
    }
}
