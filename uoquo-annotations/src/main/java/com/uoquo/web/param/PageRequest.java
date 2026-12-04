/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */
package com.uoquo.web.param;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 分页查询入参.<br>
 * 支持两种分页方式，由是否传入 {@code nextCursor} 决定：
 * <ul>
 *   <li><b>游标分页</b>：{@code nextCursor} 不为空时，<b>优先使用游标分页，忽略 {@code pageNum} 参数</b>。
 *   游标是上一页 {@link com.uoquo.mybatis.page.PageResult#getNextCursor()} 返回的值，首页不传。
 *   游标分页不统计总数，返回的 total 为 -1。</li>
 *   <li><b>页码分页</b>：{@code nextCursor} 为空时，按 {@code pageNum} 和 {@code pageSize} 分页，
 *   是否统计总数由服务端的分页方式决定（精准分页或模糊分页）。</li>
 * </ul>
 * 注意：同时传入 {@code nextCursor} 和 {@code pageNum} 时，{@code pageNum} 不生效，不会报错。
 * 游标分页的 {@code pageSize} 仍然有效，用于确定每页条数。
 */
@Schema(description = "分页查询请求入参")
public class PageRequest {

    @Schema(description = "当前页码（从1开始）")
    private int pageNum;

    @Schema(description = "每页数量（默认10条）")
    private int pageSize;

    @Schema(description = "游标（游标分页使用）：上一页返回的 nextCursor，首页不传。统一以字符串传输，避免 Long 类型 ID 在前端丢失精度")
    private String nextCursor;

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

    @Override
    public String toString() {
        return "PageRequest{" +
            "pageNum=" + pageNum +
            ", pageSize=" + pageSize +
            ", nextCursor=" + nextCursor +
            '}';
    }
}
