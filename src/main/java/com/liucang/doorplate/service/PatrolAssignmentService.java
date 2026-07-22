package com.liucang.doorplate.service;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class PatrolAssignmentService {
    private final DatabaseService db;
    private final BusinessSupportService support;

    public PatrolAssignmentService(DatabaseService db, BusinessSupportService support) {
        this.db = db;
        this.support = support;
    }

    /** 审核通过后创建一条未完成的自动巡查任务，并分配给当前任务量最少的民警。 */
    public Map<String, Object> assignAfterApproval(long houseId, long createdBy, String reason) {
        String title = "自动巡查：" + reason;
        if (db.count("SELECT COUNT(*) FROM patrol_task WHERE house_id=? AND title=? AND status IN ('PENDING','IN_PROGRESS','OVERDUE')", houseId, title) > 0) {
            return Map.of("created", false);
        }
        Map<String, Object> police = db.one("SELECT u.id,u.real_name AS realName,COUNT(CASE WHEN pt.status IN ('PENDING','IN_PROGRESS','OVERDUE') THEN pt.id END) AS activeCount,MAX(CASE WHEN pt.title LIKE '自动巡查：%' THEN pt.created_at END) AS lastAutoAt FROM sys_user u LEFT JOIN patrol_task pt ON pt.police_id=u.id WHERE u.role='POLICE' AND u.status=1 GROUP BY u.id,u.real_name ORDER BY activeCount,(lastAutoAt IS NOT NULL),lastAutoAt,u.id LIMIT 1");
        if (police == null) return Map.of("created", false);
        Map<String, Object> house = db.one("SELECT CONCAT(c.name,' / ',b.name,' / ',h.unit_no,h.room_no) AS houseName FROM house h JOIN building b ON b.id=h.building_id JOIN community c ON c.id=b.community_id WHERE h.id=?", houseId);
        String houseName = house == null ? "房屋" : String.valueOf(house.get("houseName"));
        Map<String, Object> values = new HashMap<>();
        values.put("title", title); values.put("houseId", houseId); values.put("policeId", police.get("id"));
        values.put("description", "系统因" + reason + "自动生成，请核对房屋、人员登记及现场安全情况。");
        values.put("plannedDate", LocalDate.now().plusDays(1)); values.put("createdBy", createdBy);
        long taskId = db.insert("INSERT INTO patrol_task(title,house_id,police_id,description,planned_date,priority,status,created_by) VALUES(:title,:houseId,:policeId,:description,:plannedDate,'NORMAL','PENDING',:createdBy)", values).longValue();
        long policeId = ((Number) police.get("id")).longValue();
        support.message(policeId, "新的自动巡查任务", "房屋" + houseName + "因" + reason + "需要巡查，任务已分配给您，请及时处理。", "PATROL", "PATROL", taskId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("created", true); result.put("taskId", taskId); result.put("policeId", policeId); result.put("policeName", police.get("realName"));
        return result;
    }
}
