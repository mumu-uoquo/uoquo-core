/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */

package com.uoquo.mybatis.page;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/**
 * 描述：分页返回对象. <br>
 * 说明：查询的分页数据组装到该类中.<br>
 * 日期：2018-01-30 13:14 <br>
 * 变更：
 * <pre>
 * Version      Date           ModifiedBy       Content
 * --------     ----------     ------------     -----------------------
 * 1.0          2018-01-30     xuhz.           创建
 * </pre>
 * @since   JDK 1.8
 * @version 1.0
 * @author  uoquo team
 */
@Schema(description = "分页信息")
public class PageResult<E> {

    /**
     * 当前页码（从1开始）.
     */
    @Schema(name = "pageNum", description = "当前页码（从1开始）")
    private int pageNum = 1;

    /**
     * 每页数据量.
     */
    @Schema(name = "pageSize", description = "每页数据量")
    private int pageSize   = PageList.DEFAULT_PAGE_SIZE;

    /**
     * 当前页数量.
     */
    @Schema(name = "size", description = "当前页数量")
    private int size;

    /**
     * 总数据量.
     */
    @Schema(name = "total", description = "总数据量")
    private long total;

    /**
     * 总页数.
     */
    @Schema(name = "pages", description = "总页数")
    private int pages;

    /**
     * 是否有上一页.
     */
    @Schema(name = "prevPage", description = "是否有上一页")
    private boolean prevPage = false;

    /**
     * 是否有下一页.
     */
    @Schema(name = "nextPage", description = "是否有下一页")
    private boolean nextPage = false;

    /**
     * 上一页游标（仅游标分页有值，为本页第一条记录的游标值）.
     */
    @Schema(name = "prevCursor", description = "上一页游标，仅游标分页使用；没有上一页时为空")
    private String prevCursor;

    /**
     * 下一页游标（仅游标分页有值，为本页最后一条记录的游标值）.
     */
    @Schema(name = "nextCursor", description = "下一页游标，仅游标分页使用；没有下一页时为空")
    private String nextCursor;

    /**
     * 数据集（继承父类）.
     */
    @Schema(name = "result", description = "数据集")
    private List<E> result = new ArrayList<E>();

    /**
     * 构造函数（主要用于反序列化）
     */
    public PageResult() {
    }

    /**
     * 构造函数.
     */
    public PageResult(List<? extends E> list) {
        if (list instanceof PageList) {
            PageList<E> page = (PageList<E>) list;
            this.pageNum  = page.getPageNum();
            this.pageSize = page.getPageSize();
            this.size  = page.size();
            this.total = page.getTotal();
            this.pages = page.getPages();
            this.prevPage = page.hasPrevPage();
            this.nextPage = page.hasNextPage();
            this.result.addAll(list);
        } else if (list != null) {
            this.pageSize = list.size();
            this.size  = this.pageSize;
            this.total = this.pageSize;
            this.pages = this.pageSize > 0 ? 1 : 0;
            this.prevPage = false;
            this.nextPage = false;
            this.result.addAll(list);
        }
    }

    /**
     * 封装结果集.<br>
     * 注意：
     * <ul>
     *   <li>传入 {@link PageList} 时，分页信息（总数、是否有下一页）取自 PageList，模糊分页时 total 为 -1（表示未统计）。</li>
     *   <li>传入普通 List 时，视为完整、未分页的结果集，total 为条数，nextPage 为 false。
     *   分页查询结果（如 limit 截取后的数据）不要用此方法，应使用 PageList 或 {@link #ofCursor(PageList, Function)}。</li>
     * </ul>
     */
    public static <E> PageResult<E> of(List<? extends E> list) {
        return new PageResult<E>(list);
    }

    /**
     * 用原分页对象的分页信息，封装转换后的数据.<br>
     * 典型场景：查询结果需要转换为 DTO 时，用原 {@link PageList} 保留页码、总数和是否有下一页等信息，
     * 只替换数据内容。<br>
     * 注意：
     * <ul>
     *   <li>分页信息（pageNum、pageSize、total、pages、prevPage、nextPage）全部取自 page，与 data 的条数无关。</li>
     *   <li>page 为模糊分页时，total 为 -1（表示未统计），pages 为 0。</li>
     *   <li>不会设置 nextCursor，游标分页请使用 {@link #ofCursor(PageList, Function)}。</li>
     * </ul>
     *
     * @param page 原分页对象，提供分页信息
     * @param data 转换后的数据（一般与 page 的记录一一对应）
     * @param <E>  转换后的元素类型
     * @param <T>  原分页对象的元素类型
     * @return 分页结果
     */
    public static <E, T> PageResult<E> of(PageList<T> page, List<? extends E> data) {
        PageResult<E> result = new PageResult<E>(data);
        result.pageNum  = page.getPageNum();
        result.pageSize = page.getPageSize();
        result.total = page.getTotal();
        result.pages = page.getPages();
        result.prevPage = page.hasPrevPage();
        result.nextPage = page.hasNextPage();
        return result;
    }

    /**
     * 封装游标分页查询结果（由 app-core 的 PageHelper.startCursor 产生的 PageList）.<br>
     * PageList 已经去掉多出的一条，是否有下一页取自 {@link PageList#hasNextPage()}。
     * 游标分页不统计总数，因此 total 为 -1，pages 为 0。
     *
     * @param page     游标分页结果
     * @param cursorOf 从记录中取出游标值的函数，返回值可以是 String、Long、Integer 等任意类型（如雪花 ID、数据库自增 ID），
     *                 最终统一用 {@link String#valueOf(Object)} 转为字符串返回。返回 null 时 nextCursor 为 null
     * @param <E>      记录类型
     * @return 分页结果
     */
    public static <E> PageResult<E> ofCursor(PageList<E> page, Function<? super E, ?> cursorOf) {
        PageResult<E> result = new PageResult<E>();
        result.pageSize = page.getPageSize();
        result.size = page.size();
        result.total = -1;
        result.pages = 0;
        result.prevPage = page.hasPrevPage();
        result.nextPage = page.hasNextPage();
        result.result.addAll(page);
        // 先判断是否有上一页、下一页，只有对应方向存在时才填充游标：prevCursor 取第一条，nextCursor 取最后一条
        if (!page.isEmpty()) {
            if (result.prevPage) {
                Object first = cursorOf.apply(page.get(0));
                result.prevCursor = (first == null) ? null : String.valueOf(first);
            }
            if (result.nextPage) {
                Object last = cursorOf.apply(page.get(page.size() - 1));
                result.nextCursor = (last == null) ? null : String.valueOf(last);
            }
        }
        return result;
    }

    /**
     * 用游标分页对象的分页信息，封装转换后的数据，并生成游标.<br>
     * 典型场景：游标查询结果需要转换为 DTO 时使用，等价于 {@code ofCursor(PageList.of(page, data), cursorOf)}。<br>
     * 游标由 data 中的元素计算，因此 cursorOf 应作用于转换后的 DTO。
     *
     * @param page     游标分页结果，提供分页信息（是否有上一页、下一页）
     * @param data     转换后的数据（与 page 的记录一一对应）
     * @param cursorOf 从转换后的记录中取出游标值的函数
     * @param <E>      转换后的元素类型
     * @param <T>      原分页对象的元素类型
     * @return 分页结果
     */
    public static <E, T> PageResult<E> ofCursor(PageList<T> page, List<? extends E> data, Function<? super E, ?> cursorOf) {
        return ofCursor(PageList.of(page, data), cursorOf);
    }

    /**
     * 返回一个空对象
     */
    public static <E> PageResult<E> empty() {
        return new PageResult<E>(Collections.emptyList());
    }

    public int getPageNum() {
        return pageNum;
    }

    public void setPageNum(int pageNum) {
        this.pageNum = pageNum;
    }

    public int getPageSize() {
        return pageSize;
    }

    public void setPageSize(int pageSize) {
        this.pageSize = pageSize;
    }

    public int getSize() {
        return size;
    }

    public void setSize(int size) {
        this.size = size;
    }

    public long getTotal() {
        return total;
    }

    public void setTotal(long total) {
        this.total = total;
    }

    public int getPages() {
        return pages;
    }

    public void setPages(int pages) {
        this.pages = pages;
    }

    public boolean isPrevPage() {
        return prevPage;
    }

    public void setPrevPage(boolean prevPage) {
        this.prevPage = prevPage;
    }

    public boolean isNextPage() {
        return nextPage;
    }

    public void setNextPage(boolean nextPage) {
        this.nextPage = nextPage;
    }

    public String getPrevCursor() {
        return prevCursor;
    }

    public void setPrevCursor(String prevCursor) {
        this.prevCursor = prevCursor;
    }

    public String getNextCursor() {
        return nextCursor;
    }

    public void setNextCursor(String nextCursor) {
        this.nextCursor = nextCursor;
    }

    public List<E> getResult() {
        return result;
    }

    public void setResult(List<E> result) {
        this.result = result;
    }

    /**
     * 格式化为JSON字符串.
     * @return JSON字符串
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"pageNum\":").append(this.pageNum).append(",");
        sb.append("\"pageSize\":").append(this.pageSize).append(",");
        sb.append("\"size\":").append(this.size).append(",");
        sb.append("\"total\":").append(this.total).append(",");
        sb.append("\"pages\":").append(this.pages).append(",");
        sb.append("\"prevPage\":").append(this.prevPage).append(",");
        sb.append("\"nextPage\":").append(this.nextPage).append(",");
        sb.append("\"prevCursor\":").append(this.prevCursor == null ? "null" : "\"" + this.prevCursor + "\"").append(",");
        sb.append("\"nextCursor\":").append(this.nextCursor == null ? "null" : "\"" + this.nextCursor + "\"").append(",");
        sb.append("\"result\":").append(this.result.toString());
        sb.append("}");
        return sb.toString();
    }

}
