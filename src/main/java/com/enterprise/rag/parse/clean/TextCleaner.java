package com.enterprise.rag.parse.clean;

import java.util.List;
import java.util.regex.Pattern;

import com.enterprise.rag.parse.model.Block;

/**
 * 文本清洗:空白归一化 + 乱码检测。
 * 页眉页脚/水印的去除规则待 M1 真实文档验证阶段按语料调优(当前不做激进删除,避免误删正文)。
 */
public final class TextCleaner {

    /** 典型的 PDF 提取乱码字符序列 */
    private static final Pattern MOJIBAKE = Pattern.compile("[�]|锟斤拷|Ã|Â|â€");

    private TextCleaner() {
    }

    /** 全角/不换行空格归一为半角空格,剔除控制字符,折叠连续空白,去首尾空白。 */
    public static String normalizeWhitespace(String text) {
        if (text == null) {
            return "";
        }
        return text.replace(' ', ' ').replace('　', ' ')
                .replaceAll("\\p{Cc}", " ")
                .replaceAll("\\s+", " ").trim();
    }

    /** 块级乱码检测:任一块含典型乱码序列即标记整篇文档编码可疑。 */
    public static boolean hasEncodingIssue(List<Block> blocks) {
        for (Block block : blocks) {
            if (block.hasText() && MOJIBAKE.matcher(block.text()).find()) {
                return true;
            }
            if (block.tableRows() != null) {
                for (var row : block.tableRows()) {
                    for (String cell : row) {
                        if (MOJIBAKE.matcher(cell).find()) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }
}
