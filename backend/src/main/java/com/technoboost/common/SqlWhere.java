package com.technoboost.common;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Small helper to build parameterised WHERE clauses safely. */
public class SqlWhere {

    private final List<String> clauses = new ArrayList<>();
    private final MapSqlParameterSource params;

    public SqlWhere() {
        this(new MapSqlParameterSource());
    }

    public SqlWhere(MapSqlParameterSource params) {
        this.params = params;
    }

    public SqlWhere add(String clause) {
        clauses.add(clause);
        return this;
    }

    public SqlWhere eq(String column, String param, Object value) {
        if (value != null && !(value instanceof String s && s.isBlank())) {
            clauses.add(column + " = :" + param);
            params.addValue(param, value);
        }
        return this;
    }

    public SqlWhere in(String column, String param, Collection<?> values) {
        if (values != null && !values.isEmpty()) {
            clauses.add(column + " IN (:" + param + ")");
            params.addValue(param, values);
        }
        return this;
    }

    public SqlWhere ilike(String expression, String param, String value) {
        if (value != null && !value.isBlank()) {
            clauses.add(expression + " ILIKE :" + param);
            params.addValue(param, "%" + value.trim().replace("%", "\\%").replace("_", "\\_") + "%");
        }
        return this;
    }

    public SqlWhere param(String name, Object value) {
        params.addValue(name, value);
        return this;
    }

    public String sql() {
        return clauses.isEmpty() ? "" : " WHERE " + String.join(" AND ", clauses);
    }

    public String andSql() {
        return clauses.isEmpty() ? "" : " AND " + String.join(" AND ", clauses);
    }

    public MapSqlParameterSource params() {
        return params;
    }
}
