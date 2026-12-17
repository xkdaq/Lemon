package com.lemon.biz.ai.service;

import com.lemon.biz.content.dto.QuestionReqs.OptionItem;
import com.lemon.biz.content.entity.ExamModule;
import com.lemon.biz.content.entity.Question;
import com.lemon.biz.content.entity.QuestionBank;
import com.lemon.biz.content.enums.QuestionType;
import com.lemon.biz.content.mapper.ExamModuleMapper;
import com.lemon.biz.content.mapper.QuestionBankMapper;
import com.lemon.common.HtmlUtil;
import com.lemon.common.JsonUtil;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

/**
 * AI 解析的提示词，以及对返回内容的清理。
 * <p>
 * 发给 AI 的是：科目（模块 · 题库）、题型、题干、选项、标准答案和题库自带的解析（有的话）。
 * 带上标准答案和原解析，AI 就不会自己另给一个答案，讲解也和题库一致。
 * 要求输出纯文本（用户端和后台编辑都按纯文本处理）；AI 觉得答案有误时在末尾加「[答案存疑]」，
 * 这一行不给用户看，只在后台标记出来供核对。
 */
@Component
@RequiredArgsConstructor
public class AiPrompt {

    static final String DOUBT_MARK = "[答案存疑]";

    static final String SYSTEM = """
            你是一位经验丰富的辅导老师，正在给备考的学生讲解一道选择题。请根据题目、选项和标准答案写一段解析。
            要求：
            1. 一律以给出的标准答案为准来讲解，不要另给答案。
            2. 结构：先写「【考点】」，用一两句话点明考查的知识点；再写「【解析】」，讲清楚正确答案为什么对；最后写「【选项分析】」，每个选项单独一行，以选项字母开头（如「A. 错误。……」）。判断题不写选项分析，在【解析】里说明判断依据。
            3. 讲清楚原理和容易混淆的地方，语言准确、简洁，像老师讲题一样，总字数控制在 300～500 字。
            4. 只输出纯文本：不要使用 Markdown（不要出现 #、**、表格、代码块），不要寒暄，不要复述题目。
            5. 题目中的 [图片] 表示原题有图片而你看不到，不要编造图片内容。
            6. 只有当你非常确定标准答案是错的时，在全文最后单独一行输出「[答案存疑]」，正文仍按标准答案讲解；否则不要输出这一行。
            """;

    private static final TypeReference<List<OptionItem>> OPTIONS_TYPE = new TypeReference<>() {
    };
    private static final int MAX_ANALYSIS = 1500;

    private final QuestionBankMapper bankMapper;
    private final ExamModuleMapper moduleMapper;

    public record Built(String user) {
    }

    public Built build(Question q) {
        QuestionType type = QuestionType.of(q.getType());
        StringBuilder sb = new StringBuilder();
        String subject = subject(q);
        if (!subject.isEmpty()) {
            sb.append("科目：").append(subject).append('\n');
        }
        sb.append("题型：").append(type.getLabel()).append('\n');
        sb.append("题目：").append(HtmlUtil.htmlToText(q.getStem())).append('\n');
        List<OptionItem> options = JsonUtil.parse(q.getOptions(), OPTIONS_TYPE);
        if (options == null || options.isEmpty()) {
            options = type == QuestionType.JUDGE
                    ? List.of(new OptionItem("A", "正确"), new OptionItem("B", "错误")) : List.of();
        }
        sb.append("选项：\n");
        for (OptionItem o : options) {
            sb.append(o.key()).append(". ").append(HtmlUtil.htmlToText(o.content())).append('\n');
        }
        String answer = q.getAnswer() == null ? "" : q.getAnswer();
        if (type == QuestionType.JUDGE) {
            String key = answer;
            answer = options.stream().filter(o -> o.key().equals(key)).map(OptionItem::content).findFirst().orElse(answer);
        }
        sb.append("标准答案：").append(answer).append('\n');
        String analysis = HtmlUtil.htmlToText(q.getAnalysis());
        if (!analysis.isBlank()) {
            if (analysis.length() > MAX_ANALYSIS) {
                analysis = analysis.substring(0, MAX_ANALYSIS) + "…";
            }
            sb.append("题库自带的解析（可能比较简略，供参考，可以在此基础上展开）：\n").append(analysis).append('\n');
        }
        return new Built(sb.toString());
    }

    /** 模块 · 题库，如「政治 · 肖秀荣1000题」 */
    private String subject(Question q) {
        QuestionBank bank = q.getBankId() == null ? null : bankMapper.selectById(q.getBankId());
        ExamModule module = q.getModuleId() == null ? null : moduleMapper.selectById(q.getModuleId());
        StringBuilder sb = new StringBuilder();
        if (module != null) {
            sb.append(module.getName());
        }
        if (bank != null) {
            sb.append(sb.isEmpty() ? "" : " · ").append(bank.getName());
        }
        return sb.toString();
    }

    // ==================== 返回内容清理 ====================

    static boolean hasDoubt(String text) {
        return text != null && text.contains(DOUBT_MARK);
    }

    /** 去掉「[答案存疑]」和 AI 偶尔还会带的 Markdown 符号 */
    static String clean(String text) {
        if (text == null) {
            return "";
        }
        String s = text.replace(DOUBT_MARK, "")
                .replace("**", "")
                // 行首只认空格 / Tab：\s 会跨过换行把上面的空行一起吃掉
                .replaceAll("(?m)^[ \\t]{0,3}#{1,6}[ \\t]*", "")
                .replaceAll("(?m)^[ \\t]*[-*][ \\t]+", "")
                .replaceAll("[ \\t]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n");
        return s.strip();
    }

    /** 生成中的部分内容：除 clean 外，末尾正在输出的「[答案存疑]」前半截也先藏起来 */
    static String cleanPartial(String text) {
        String s = text;
        int i = s.lastIndexOf('[');
        if (i >= 0 && DOUBT_MARK.startsWith(s.substring(i))) {
            s = s.substring(0, i);
        }
        return clean(s);
    }
}
