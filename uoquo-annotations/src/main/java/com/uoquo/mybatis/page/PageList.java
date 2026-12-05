/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */

package com.uoquo.mybatis.page;

import java.io.Serial;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 描述：分页集合对象. <br>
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
public class PageList<E> extends ArrayList<E> {
    
    /**
     * serialVersionUID .
     */
    @Serial
    private static final long serialVersionUID = 8021975116706013012L;

    /**
     * 每页默认数据量（10条）.
     */
    public static final int DEFAULT_PAGE_SIZE = 10;

    /**
     * 当前页码（从1开始）.
     */
    private int pageNum = 1;
    
    /**
     * 每页数据量.
     */
    private int pageSize   = DEFAULT_PAGE_SIZE;
    
    /**
     * 总数据量.
     */
    private long total;
    
    /**
     * 总页数.
     */
    private int pages;

    /**
     * 是否有上一页.
     */
    private Boolean hasPrevPage = null;
    
    /**
     * 是否有下一页.
     */
    private Boolean hasNextPage = null;

    /**
     * 精准分页.
     */
    private transient boolean count = true;
    
    /**
     * 分页起始行.
     */
    private transient int bgnRow;
    
    /**
     * 分页结束行.
     */
    private transient int endRow;

    /**
     * 是否为游标分页（不使用偏移量，SQL 的 WHERE 条件由业务层自行拼接游标）.
     */
    private transient boolean cursor;

    /**
     * 游标翻页方向（仅游标分页有效）.
     */
    private transient CursorDirection cursorDirection = CursorDirection.NEXT;

    /**
     * 基准排序（展示顺序），默认正序.
     */
    private transient SortOrder cursorSort = SortOrder.ASC;

    /**
     * 游标列（仅注入模式有效，为空时为声明式模式）.
     */
    private transient String cursorColumn;

    /**
     * 游标值（为空表示首页，没有游标条件）.
     */
    private transient Object cursorValue;

    /**
     * 创建游标分页对象（不统计总数，不使用偏移量）.<br>
     * 插件会按 {@code pageSize + 1} 生成 LIMIT，多出的一条用于判断是否有下一页，裁剪后只返回 pageSize 条。
     * <ul>
     *   <li>注入模式（cursorColumn 不为空）：插件在 WHERE 中追加游标条件，并生成 ORDER BY。</li>
     *   <li>声明式模式（cursorColumn 为空）：业务 SQL 自行使用 ${cursorOp}、${cursorOrder} 拼接条件和排序。</li>
     * </ul>
     * 向前翻页（PREV）时结果会在裁剪后反转为正序。
     * @param pageSize     每页数据量
     * @param sort         基准排序（展示顺序），为空时按 ASC 处理
     * @param direction    翻页方向，为空时按 NEXT 处理
     * @param cursorValue  游标值，首页传 null 或空字符串；PREV 必须提供
     * @param cursorColumn 游标列（注入模式），声明式模式传 null
     * @param <E>          元素类型
     * @return 游标分页对象
     */
    public static <E> PageList<E> newCursor(int pageSize, SortOrder sort, CursorDirection direction,
                                            Object cursorValue, String cursorColumn) {
        PageList<E> page = new PageList<E>(1, pageSize, false);
        page.cursor = true;
        page.cursorSort = (sort == null) ? SortOrder.ASC : sort;
        page.cursorDirection = (direction == null) ? CursorDirection.NEXT : direction;
        page.cursorColumn = cursorColumn;
        // 空字符串视为首页（无游标）
        page.cursorValue = (cursorValue == null || "".equals(cursorValue)) ? null : cursorValue;
        // 注入模式下向前翻页需要游标值来生成 WHERE 条件；声明式模式由业务 SQL 自行处理
        if (cursorColumn != null && page.cursorDirection == CursorDirection.PREV && page.cursorValue == null) {
            throw new IllegalArgumentException("注入模式下向前翻页必须提供游标值（prevCursor）");
        }
        return page;
    }
    
    public PageList() {
        super();
    }
    
    /**
     * 构造函数.
     * @param pageNum  当前页码
     * @param pageSize 页面大小
     */
    public PageList(int pageNum, int pageSize) {
        this(pageNum, pageSize, true);
    }

    /**
     * 构造函数.
     * @param pageNum  当前页码
     * @param pageSize 页面大小
     * @param count    是否精准分页
     */
    public PageList(int pageNum, int pageSize, boolean count) {
        // 参数合理化处理
        if (pageNum <= 0) {
            pageNum = 1; // 默认第一页
        }
        if (pageSize <= 0) {
            pageSize = DEFAULT_PAGE_SIZE;
        }
        this.pageNum  = pageNum;
        this.pageSize = pageSize;
        this.count    = count;
        
        calculateBeginAndEndRow();
    }

    public PageList(List<? extends E> list) {
        if (list instanceof PageList) {
            PageList<E> page = (PageList<E>) list;
            this.pageNum  = page.getPageNum();
            this.pageSize = page.getPageSize();
            this.total = page.getTotal();
            this.pages = page.getPages();
            this.hasPrevPage = page.hasPrevPage();
            this.hasNextPage = page.hasNextPage();
            super.addAll(list);
        } else if (list != null) {
            this.pageSize = list.size();
            this.total = this.pageSize;
            this.pages = this.pageSize > 0 ? 1 : 0;
            this.hasPrevPage = false;
            this.hasNextPage = false;
            super.addAll(list);
        }
    }
    public static <E> PageList<E> of(List<? extends E> list) {
        return new PageList<E>(list);
    }
    public static <E, T> PageList<E> of(PageList<T> page, List<? extends E> data) {
        PageList<E> result = new PageList<E>();
        result.pageNum  = page.getPageNum();
        result.pageSize = page.getPageSize();
        result.total = page.getTotal();
        result.pages = page.getPages();
        result.hasPrevPage = page.hasPrevPage();
        result.hasNextPage = page.hasNextPage();
        result.addAll(data);
        return result;
    }
    
    /**
     * 计算起止行号.
     */
    private void calculateBeginAndEndRow() {
        this.bgnRow = (this.pageNum - 1) * this.pageSize;
        this.endRow = this.pageNum * this.pageSize;
        // 模糊查询时，比需要的多查询一条数据，便于判断是否有下一页
        if (!this.count) {
            this.endRow += 1;
            this.total   = -1;
        }
    }
    
    /**
     * 设置总数据量.<br>
     * 注：如果总数据量为负数，则会执行模糊分页操作
     * @param total 总数据量
     */
    public void setTotal(long total) {
        this.total = total;
        // 分页合理化，针对不合理的页码自动处理
        if (total < 0) {
            this.pages = 0;
            this.count = false;
        } else {
            this.pages = (int) Math.ceil((double) total /  this.pageSize);
            //this.pageNum = (this.pageNum > this.pages) ? (this.pages == 0) ? 1 : this.pages : this.pageNum;
            if (this.pageNum > this.pages) {
                if (this.pages == 0) {
                    this.pageNum = 1;
                } else {
                    this.pageNum = this.pages;
                }
            }
        }
        calculateBeginAndEndRow();
    }

    public long getTotal() {
        return total;
    }
    
    public List<E> getResult() {
        return this;
    }
    
    public int getPageNum() {
        return pageNum;
    }

    public int getPageSize() {
        return pageSize;
    }

    public int getPages() {
        return pages;
    }

    /**
     * 是否为游标分页.
     */
    public boolean isCursor() {
        return cursor;
    }

    /**
     * 游标翻页方向.
     */
    public CursorDirection getCursorDirection() {
        return cursorDirection;
    }

    /**
     * 实际查询使用的排序方向（ORDER BY 的方向）.
     */
    public SortOrder getCursorOrder() {
        return cursorDirection.effectiveOrder(cursorSort);
    }

    /**
     * 实际查询使用的游标比较符（{@code >} 或 {@code <}）.
     */
    public String getCursorOperator() {
        return cursorDirection.operator(cursorSort);
    }

    /**
     * 游标列，为空时表示声明式模式（由业务 SQL 自行拼接游标条件）.
     */
    public String getCursorColumn() {
        return cursorColumn;
    }

    /**
     * 游标值，首页时为空.
     */
    public Object getCursorValue() {
        return cursorValue;
    }

    /**
     * 是否携带游标（即非首页）.
     */
    public boolean hasCursor() {
        return cursorValue != null;
    }

    public boolean isCount() {
        return count;
    }

    public int getBgnRow() {
        return bgnRow;
    }

    public int getEndRow() {
        return endRow;
    }
    
    /**
     * 是否有下一页.
     * @return 下一页标识
     */
    public boolean hasNextPage() {
        if (hasNextPage != null) {
            return hasNextPage;
        }
        if (this.count) {
            // 精准分页，则根据页码判断
            this.hasNextPage = this.pages > this.pageNum;
        } else {
            // 模糊分页，则根据返回的数据量与页面大小判断
            this.hasNextPage = this.size() > this.pageSize;
        }
        return hasNextPage;
    }
    
    public void setHasNextPage(Boolean hasNextPage) {
        this.hasNextPage = hasNextPage;
    }
    
    /**
     * 是否有上一页.
     * @return 上一页标识
     */
    public boolean hasPrevPage() {
        if (hasPrevPage != null) {
            return hasPrevPage;
        }
        this.hasPrevPage = this.pageNum > 1;
        return hasPrevPage;
    }
    
    public void setHasPrevPage(Boolean hasPrevPage) {
        this.hasPrevPage = hasPrevPage;
    }

    /**
     * 放入查询结果.<br>
     * 注：放入前会计算是否有下一页
     */
    public void setResult(List<? extends E> list) {
        super.clear();
        // 精准分页，不处理
        if (this.count) {
            super.addAll(list);
            return;
        }
        // 模糊分页与游标分页：查询时多取了一条，数量超过 pageSize 说明还有更多数据。
        // 多出的一条位于查询顺序的末尾，裁掉即可
        boolean more = list.size() > this.pageSize;
        int size = more ? this.pageSize : list.size();
        for (int i = 0; i < size; i++) {
            super.add(list.get(i));
        }
        this.hasNextPage = more;
        if (this.cursor) {
            if (this.cursorDirection == CursorDirection.PREV) {
                // 向前翻页时查询按 DESC 排序，裁剪后反转为正序。
                // 向前翻页说明后面一定还有数据；前面是否还有数据由 more 决定
                Collections.reverse(this);
                this.hasNextPage = true;
                this.hasPrevPage = more;
            } else {
                // 向后翻页：带了游标说明前面至少有一页，首页没有游标
                this.hasPrevPage = hasCursor();
            }
        }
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
        sb.append("\"total\":").append(this.total).append(",");
        sb.append("\"pages\":").append(this.pages).append(",");
        sb.append("\"hasPrevPage\":").append(this.hasPrevPage()).append(",");
        sb.append("\"hasNextPage\":").append(this.hasNextPage()).append(",");
        sb.append("\"result\":").append(super.toString());
        sb.append("}");
        return sb.toString();
    }

}
