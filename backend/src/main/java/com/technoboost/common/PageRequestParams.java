package com.technoboost.common;

/** Normalised paging/sorting input for SQL-backed grids. */
public record PageRequestParams(int page, int size, String sort, boolean desc) {

    public static PageRequestParams of(Integer page, Integer size, String sort, String dir) {
        int p = page == null || page < 0 ? 0 : page;
        int s = size == null || size <= 0 ? 25 : Math.min(size, 500);
        return new PageRequestParams(p, s, sort, "desc".equalsIgnoreCase(dir));
    }

    public int offset() {
        return page * size;
    }
}
