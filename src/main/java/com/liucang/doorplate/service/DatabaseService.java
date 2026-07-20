package com.liucang.doorplate.service;

import com.liucang.doorplate.common.PageResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class DatabaseService {
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;

    public DatabaseService(JdbcTemplate jdbc, NamedParameterJdbcTemplate namedJdbc) {
        this.jdbc = jdbc;
        this.namedJdbc = namedJdbc;
    }

    public List<Map<String, Object>> query(String sql, Object... args) {
        return jdbc.queryForList(sql, args);
    }

    public Map<String, Object> one(String sql, Object... args) {
        List<Map<String, Object>> rows = query(sql, args);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    public int update(String sql, Object... args) {
        return jdbc.update(sql, args);
    }

    public Number insert(String sql, Map<String, ?> values) {
        var holder = new org.springframework.jdbc.support.GeneratedKeyHolder();
        namedJdbc.update(sql, new MapSqlParameterSource(values), holder);
        return holder.getKey();
    }

    public PageResult<Map<String, Object>> page(String selectSql, String countSql,
                                                 List<Object> args, int pageNum, int pageSize) {
        int safePage = Math.max(pageNum, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        long total = count(countSql, args.toArray());
        List<Object> pageArgs = new java.util.ArrayList<>(args);
        pageArgs.add(safeSize);
        pageArgs.add((safePage - 1) * safeSize);
        List<Map<String, Object>> records = query(selectSql + " LIMIT ? OFFSET ?", pageArgs.toArray());
        return new PageResult<>(records, total, safePage, safeSize);
    }
}

