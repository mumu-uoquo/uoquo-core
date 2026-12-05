/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */
package com.uoquo.mybatis.page;

/**
 * 游标分页的基准排序方向（即列表的展示顺序）.
 */
public enum SortOrder {

    /**
     * 正序.
     */
    ASC,

    /**
     * 倒序.
     */
    DESC;

    /**
     * 返回相反的排序方向.
     */
    public SortOrder reverse() {
        return this == ASC ? DESC : ASC;
    }
}
