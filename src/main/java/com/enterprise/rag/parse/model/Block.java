package com.enterprise.rag.parse.model;

import java.util.List;

/**
 * 解析中间格式的最小单元。
 *
 * @param type      块类型
 * @param level     标题层级(仅 HEADING 有意义,1~6)
 * @param text      纯文本内容(TABLE 类型为空,内容在 tableRows)
 * @param page      页码(1 起;PDF 为真实页码,PPTX 为幻灯片号,无法确定时为 null)
 * @param tableRows 表格行(TABLE 类型才有值)
 */
public record Block(BlockType type, int level, String text, Integer page, List<List<String>> tableRows) {

    public static Block heading(int level, String text, Integer page) {
        return new Block(BlockType.HEADING, level, text, page, List.of());
    }

    public static Block paragraph(String text, Integer page) {
        return new Block(BlockType.PARAGRAPH, 0, text, page, List.of());
    }

    public static Block listItem(String text, Integer page) {
        return new Block(BlockType.LIST_ITEM, 0, text, page, List.of());
    }

    public static Block code(String text, Integer page) {
        return new Block(BlockType.CODE, 0, text, page, List.of());
    }

    public static Block table(List<List<String>> rows, Integer page) {
        return new Block(BlockType.TABLE, 0, "", page, List.copyOf(rows));
    }

    public boolean hasText() {
        return text != null && !text.isBlank();
    }
}
