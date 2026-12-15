package com.chainstore.product.service.impl;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;

/**
 * 商品详情富文本的白名单清洗（防 XSS）：只保留排版、图片、表格、链接等标签和安全属性，
 * 去掉 script / style / iframe、所有事件属性（onclick 等）、style 属性，链接和图片只允许 http(s)。
 * 保存前清洗，C 端渲染时直接用清洗后的内容。
 */
final class DetailHtmlSanitizer {

    private static final Safelist SAFELIST = Safelist.relaxed()
            .addTags("hr", "s", "figure", "figcaption")
            .removeProtocols("a", "href", "ftp", "mailto")
            .addEnforcedAttribute("a", "rel", "nofollow noopener noreferrer");

    private static final Document.OutputSettings OUTPUT = new Document.OutputSettings().prettyPrint(false);

    private DetailHtmlSanitizer() {
    }

    /** 清洗后的 HTML；null 或空白返回空串。 */
    static String clean(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        return Jsoup.clean(html, "", SAFELIST, OUTPUT);
    }
}
