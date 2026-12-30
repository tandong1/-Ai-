package com.study.service;

import com.study.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service @RequiredArgsConstructor
public class ProductOrderService {
    private final JdbcTemplate jdbc;
    public List<Map<String,Object>> orders() {
        return jdbc.queryForList("SELECT id,gift_name,sku_snapshot,points_cost,status,recipient,contact_info,delivery_address,tracking_company,tracking_no FROM exchange_records ORDER BY id DESC LIMIT 200");
    }
    @Transactional
    public void transition(long id,String action,String company,String tracking,String reason) {
        var found=jdbc.queryForList("SELECT user_id,gift_id,sku_id FROM exchange_records WHERE id=?",id);
        if(found.isEmpty())throw new BusinessException("订单不存在");
        var ref=found.get(0);
        Integer balance=jdbc.queryForObject("SELECT total_points FROM users WHERE id=? FOR UPDATE",Integer.class,ref.get("user_id"));
        var gift=jdbc.queryForMap("SELECT stock FROM gifts WHERE id=? FOR UPDATE",ref.get("gift_id"));
        if(ref.get("sku_id")!=null)jdbc.queryForMap("SELECT id FROM gift_skus WHERE id=? FOR UPDATE",ref.get("sku_id"));
        var order=jdbc.queryForMap("SELECT * FROM exchange_records WHERE id=? FOR UPDATE",id);
        String state=(String)order.get("status");
        if("cancel".equals(action)) {
            if("cancelled".equals(state))return;
            if(!"pending".equals(state))throw new BusinessException("仅未发货订单可取消退款");
            if(reason==null || reason.isBlank() || reason.length()>500)throw new BusinessException("请填写取消原因（最多500字）");
            int cost=((Number)order.get("points_cost")).intValue();
            int after=Math.addExact(balance,cost);
            jdbc.update("UPDATE users SET total_points=?,updated_at=NOW() WHERE id=?",after,ref.get("user_id"));
            if(ref.get("sku_id")!=null) {
                jdbc.update("UPDATE gift_skus SET stock=stock+1 WHERE id=?",ref.get("sku_id"));
                jdbc.update("UPDATE gifts SET stock=(SELECT COALESCE(SUM(stock),0) FROM gift_skus WHERE gift_id=? AND is_active=TRUE),points_required=COALESCE((SELECT MIN(points_required) FROM gift_skus WHERE gift_id=? AND is_active=TRUE AND stock>0),points_required) WHERE id=?",ref.get("gift_id"),ref.get("gift_id"),ref.get("gift_id"));
            } else if(((Number)gift.get("stock")).intValue()>=0)jdbc.update("UPDATE gifts SET stock=stock+1 WHERE id=?",ref.get("gift_id"));
            jdbc.update("INSERT INTO points_records(user_id,change_type,change_amount,source_type,source_id,description,balance_after) VALUES (?,'earn',?,'exchange_refund',?,'取消兑换退还积分',?)",ref.get("user_id"),cost,id,after);
            jdbc.update("UPDATE exchange_records SET status='cancelled',cancel_reason=? WHERE id=?",reason,id);
        } else if("ship".equals(action)) {
            if(company==null || company.isBlank() || company.length()>100 || tracking==null || tracking.isBlank() || tracking.length()>100)throw new BusinessException("请填写物流公司及单号（最多100字）");
            if("shipped".equals(state) && company.equals(order.get("tracking_company")) && tracking.equals(order.get("tracking_no")))return;
            if(!"pending".equals(state))throw new BusinessException("当前状态不能发货");
            jdbc.update("UPDATE exchange_records SET status='shipped',tracking_company=?,tracking_no=? WHERE id=?",company,tracking,id);
        } else if("complete".equals(action)) {
            if("completed".equals(state))return;
            if(!Set.of("pending","shipped").contains(state))throw new BusinessException("当前状态不能完成");
            jdbc.update("UPDATE exchange_records SET status='completed',completed_at=NOW() WHERE id=?",id);
        } else throw new BusinessException("未知订单操作");
    }
}
