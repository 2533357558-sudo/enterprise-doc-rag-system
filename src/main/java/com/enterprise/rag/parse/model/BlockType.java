package com.enterprise.rag.parse.model;

/**
 * 解析中间格式的块类型。
 * 标题层级是分块(M2)的重要依据;表格保留行列结构,避免条款藏在表格里时被破坏。
 */
public enum BlockType {
    /** 标题,level 1~6 */
    HEADING,
    /** 普通段落 */
    PARAGRAPH,
    /** 表格,内容在 {@code tableRows} 中,首行通常是表头 */
    TABLE,
    /** 列表项 */
    LIST_ITEM,
    /** 代码块 */
    CODE
}
