package com.study.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.study.common.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductImportServiceTest {
    @Test void integerConversionAndBounds() {
        assertEquals(2,ProductImportService.points(100));
        assertEquals(15,ProductImportService.points(990));
        assertEquals(30,ProductImportService.points(1990));
        assertEquals(149,ProductImportService.points(9900));
        assertThrows(BusinessException.class,()->ProductImportService.points(0));
        assertThrows(BusinessException.class,()->ProductImportService.points(Long.MAX_VALUE));
    }
    @Test void manualDraftCanBeIncompleteButCannotPublish() throws Exception {
        var jdbc=mock(JdbcTemplate.class); var mapper=new ObjectMapper();
        var service=new ProductImportService(jdbc,mapper);
        when(jdbc.queryForList("SELECT * FROM product_drafts WHERE id=? FOR UPDATE",1L)).thenReturn(java.util.List.of(Map.of("version",1,"content_json","{\"sourceId\":\"123\",\"name\":\"文具\"}")));
        assertThrows(BusinessException.class,()->service.publish(1,1));
        verify(jdbc,never()).update(startsWith("INSERT INTO gifts"),any(Object[].class));
    }
    @Test void ordinaryUserTokenCannotEnterAdmin() throws Exception {
        var interceptor=new com.study.config.ProductAdminInterceptor();
        ReflectionTestUtils.setField(interceptor,"token","a".repeat(32));
        var request=new org.springframework.mock.web.MockHttpServletRequest();
        var response=new org.springframework.mock.web.MockHttpServletResponse();
        request.addHeader("Authorization","Bearer child-jwt");
        assertFalse(interceptor.preHandle(request,response,new Object()));
        assertEquals(403,response.getStatus());
        request.addHeader("X-Product-Admin-Token","a".repeat(32));
        assertTrue(interceptor.preHandle(request,new org.springframework.mock.web.MockHttpServletResponse(),new Object()));
    }
}
