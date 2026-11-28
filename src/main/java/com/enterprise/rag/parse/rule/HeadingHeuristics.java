package com.enterprise.rag.parse.rule;

import java.util.regex.Pattern;

/**
 * 标题识别启发式(PDF 与 .doc 无样式信息时共用)。
 * 规则(2026-11-27 真实文档调优):
 * 1. 编号模式:"第X章"、"2.1.1 标题"、"一、标题"、"（一）标题";
 * 2. 行长 ≤ 40;
 * 3. 不以句末标点结尾(排除编号列表项,如 "1. 请勿……本机。");
 * 4. 单级数字编号(如 "5. xxx")长度 > 20 视为列表项而非标题。
 */
public final class HeadingHeuristics {

    private static final Pattern HEADING_RE = Pattern.compile(
            "^(第\\s*[一二三四五六七八九十百千0-9]+\\s*[章节篇部分条款].*|"
                    + "\\d{1,3}(\\.\\d{1,3}){0,3}[、.．\\s]+.+|"
                    + "[一二三四五六七八九十]{1,3}[、.]\\s*.+|"
                    + "[（(][一二三四五六七八九十]{1,3}[)）]\\s*.+)$");

    private static final Pattern SENTENCE_END = Pattern.compile("[。;；,，!！?？:：.、]$");

    private static final Pattern SINGLE_NUMBER_PREFIX = Pattern.compile("^\\d{1,3}[、.)]\\s+");

    private static final int MAX_HEADING_LEN = 40;
    private static final int MAX_SINGLE_NUMBER_HEADING_LEN = 20;

    private HeadingHeuristics() {
    }

    public static boolean isHeading(String line) {
        if (line == null || line.length() > MAX_HEADING_LEN) {
            return false;
        }
        if (!HEADING_RE.matcher(line).matches()) {
            return false;
        }
        if (SENTENCE_END.matcher(line).find()) {
            return false;
        }
        // 单级数字编号的"标题"过长的,实际是列表项(如 "5. 请避免摔落……否则")
        if (SINGLE_NUMBER_PREFIX.matcher(line).find() && line.length() > MAX_SINGLE_NUMBER_HEADING_LEN) {
            return false;
        }
        return true;
    }
}
