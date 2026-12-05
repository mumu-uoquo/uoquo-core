/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */
package com.uoquo.mybatis.page;

/**
 * 游标翻页方向（相对于基准排序而言）.<br>
 * 向后翻页（NEXT）：取展示顺序中的下一批数据，实际排序与基准排序一致。<br>
 * 向前翻页（PREV）：取展示顺序中的上一批数据，实际排序与基准排序相反，查询结果需要在 Java 中反转为展示顺序。<br>
 * 比较符和排序方向只由枚举计算得出，不接受外部字符串，因此可以安全地用于 {@code ${}} 拼接。
 */
public enum CursorDirection {

    /**
     * 向后翻页：展示顺序中的下一批.
     */
    NEXT,

    /**
     * 向前翻页：展示顺序中的上一批.
     */
    PREV;

    /**
     * 计算实际查询使用的排序方向.
     * @param base 基准排序（展示顺序）
     * @return 实际 ORDER BY 使用的排序方向
     */
    public SortOrder effectiveOrder(SortOrder base) {
        return this == NEXT ? base : base.reverse();
    }

    /**
     * 计算实际查询使用的游标比较符：实际排序为正序时取大于，否则取小于.
     * @param base 基准排序（展示顺序）
     * @return {@code >} 或 {@code <}
     */
    public String operator(SortOrder base) {
        return effectiveOrder(base) == SortOrder.ASC ? ">" : "<";
    }

    /**
     * 查询结果是否需要在 Java 中反转为展示顺序.
     */
    public boolean needReverse() {
        return this == PREV;
    }
}
