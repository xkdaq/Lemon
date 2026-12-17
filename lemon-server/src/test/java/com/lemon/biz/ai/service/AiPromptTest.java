package com.lemon.biz.ai.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;

class AiPromptTest {

    @Test
    void clean_removesDoubtMarkAndMarkdown() {
        String raw = "## 【考点】\n**辩证法**的核心\n\n\n\n【选项分析】\n- A. 错误。\n- B. 正确。\n[答案存疑]";
        assertThat(AiPrompt.hasDoubt(raw)).isTrue();
        assertThat(AiPrompt.clean(raw)).isEqualTo("【考点】\n辩证法的核心\n\n【选项分析】\nA. 错误。\nB. 正确。");
    }

    @Test
    void clean_keepsBlankLineBeforeHeadingAndList() {
        String raw = "考点一。\n\n## 【解析】\n正文。\n\n\n\n- C. 错误。";
        assertThat(AiPrompt.clean(raw)).isEqualTo("考点一。\n\n【解析】\n正文。\n\nC. 错误。");
    }

    @Test
    void cleanPartial_hidesHalfPrintedDoubtMark() {
        assertThat(AiPrompt.cleanPartial("B. 正确。\n[答案")).isEqualTo("B. 正确。");
        assertThat(AiPrompt.cleanPartial("B. 正确。\n[")).isEqualTo("B. 正确。");
        // 不是存疑标记的方括号照常显示
        assertThat(AiPrompt.cleanPartial("见教材[第三章]")).isEqualTo("见教材[第三章]");
    }

    @Test
    void peak_onlyWeekdayWorkingHoursInBeijing() {
        ZoneId cn = ZoneId.of("Asia/Shanghai");
        // 2026-12-17 周四
        assertThat(AiAnalysisService.isPeak(ZonedDateTime.of(LocalDateTime.of(2026, 12, 17, 9, 0), cn))).isTrue();
        assertThat(AiAnalysisService.isPeak(ZonedDateTime.of(LocalDateTime.of(2026, 12, 17, 12, 0), cn))).isFalse();
        assertThat(AiAnalysisService.isPeak(ZonedDateTime.of(LocalDateTime.of(2026, 12, 17, 17, 59), cn))).isTrue();
        assertThat(AiAnalysisService.isPeak(ZonedDateTime.of(LocalDateTime.of(2026, 12, 17, 20, 0), cn))).isFalse();
        // 周六
        assertThat(AiAnalysisService.isPeak(ZonedDateTime.of(LocalDateTime.of(2026, 12, 19, 10, 0), cn))).isFalse();
    }
}
