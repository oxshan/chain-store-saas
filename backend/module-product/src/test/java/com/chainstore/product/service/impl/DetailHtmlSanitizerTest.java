package com.chainstore.product.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DetailHtmlSanitizerTest {

    @Test
    void removesScriptsEventHandlersAndDangerousUrls() {
        String html = DetailHtmlSanitizer.clean("""
                <p onclick="steal()" style="background:url(x)">蛋糕<script>alert(1)</script></p>
                <img src="javascript:alert(1)"><img src="data:image/png;base64,AAAA"><img src="//evil/x.png" onerror="x()">
                <a href="javascript:alert(1)">a</a><a href="mailto:x@y.z">m</a>
                <iframe src="https://evil"></iframe><object data="x"></object><style>p{}</style><svg onload="x()"></svg>
                <form action="https://evil"><input></form>""");
        assertThat(html).doesNotContain("script", "onclick", "onerror", "onload", "javascript:", "data:", "iframe", "object",
                "style", "svg", "form", "input", "mailto", "evil");
        assertThat(html).contains("<p>蛋糕</p>");
    }

    @Test
    void keepsFormattingImagesTablesAndSafeLinks() {
        String html = DetailHtmlSanitizer.clean("<h2>规格</h2><p><strong>6 寸</strong> <em>2-4 人</em></p><hr>"
                + "<img src=\"https://cdn.example.com/a.jpg\" alt=\"图\" width=\"300\">"
                + "<table><tbody><tr><td>尺寸</td></tr></tbody></table><ul><li>冷藏</li></ul>"
                + "<a href=\"https://example.com/x\">查看</a>");
        assertThat(html).contains("<h2>规格</h2>", "<strong>6 寸</strong>", "<hr>",
                "<img src=\"https://cdn.example.com/a.jpg\" alt=\"图\" width=\"300\">", "<td>尺寸</td>", "<li>冷藏</li>",
                "<a href=\"https://example.com/x\" rel=\"nofollow noopener noreferrer\">查看</a>");
    }

    @Test
    void blankBecomesEmpty() {
        assertThat(DetailHtmlSanitizer.clean(null)).isEmpty();
        assertThat(DetailHtmlSanitizer.clean("  ")).isEmpty();
        assertThat(DetailHtmlSanitizer.clean("<script>x</script>")).isEmpty();
    }
}
