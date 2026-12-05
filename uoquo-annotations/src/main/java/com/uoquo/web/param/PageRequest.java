/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */
package com.uoquo.web.param;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 分页查询入参.<br>
 * 支持三种翻页方式，由 {@code nextCursor}、{@code prevCursor} 决定，业务层负责把它们转换为翻页方向：
 * <ul>
 *   <li><b>向后翻页</b>：传入 {@code nextCursor}（上一页返回的 nextCursor），方向为 NEXT。</li>
 *   <li><b>向前翻页</b>：传入 {@code prevCursor}（当前页返回的 prevCursor），且没有 {@code nextCursor}，方向为 PREV。</li>
 *   <li><b>页码分页</b>：两个游标都不传，按 {@code pageNum} 和 {@code pageSize} 分页，
 *   是否统计总数由服务端的分页方式决定（精准分页或模糊分页）。</li>
 * </ul>
 * 注意：
 * <ul>
 *   <li>同时传入 {@code nextCursor} 和 {@code prevCursor} 时，<b>优先使用 nextCursor</b>，{@code prevCursor} 被忽略。</li>
 *   <li>游标翻页（向后或向前）时，{@code pageNum} 不生效，不会报错。</li>
 *   <li>游标翻页的 {@code pageSize} 仍然有效，用于确定每页条数。</li>
 * </ul>
 * 首页可以传 {@code nextCursor=""}（空字符串）表示从头开始，也可以不传游标改用页码分页。
 * 游标分页不统计总数，返回的 total 为 -1。
 */
@Schema(description = "分页查询请求入参")
public class PageRequest {

    @Schema(description = "当前页码（从1开始）")
    private int pageNum;

    @Schema(description = "每页数量（默认10条）")
    private int pageSize;

    @Schema(description = "向后翻页的游标：上一页返回的 nextCursor。统一以字符串传输，避免 Long 类型 ID 在前端丢失精度")
    private String nextCursor;

    @Schema(description = "向前翻页的游标：当前页返回的 prevCursor。统一以字符串传输，避免 Long 类型 ID 在前端丢失精度")
    private String prevCursor;

    public int getPageNum() {
        return pageNum < 1 ? 1 : pageNum;
    }

    public void setPageNum(int pageNum) {
        this.pageNum = pageNum;
    }

    public int getPageSize() {
        return pageSize < 1 ? 10 : pageSize;
    }

    public void setPageSize(int pageSize) {
        this.pageSize = pageSize;
    }

    public String getNextCursor() {
        return nextCursor;
    }

    public void setNextCursor(String nextCursor) {
        this.nextCursor = nextCursor;
    }

    public String getPrevCursor() {
        return prevCursor;
    }

    public void setPrevCursor(String prevCursor) {
        this.prevCursor = prevCursor;
    }

    @Override
    public String toString() {
        return "PageRequest{" +
            "pageNum=" + pageNum +
            ", pageSize=" + pageSize +
            ", nextCursor=" + nextCursor +
            ", prevCursor=" + prevCursor +
            '}';
    }
}
