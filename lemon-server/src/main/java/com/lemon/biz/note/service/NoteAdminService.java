package com.lemon.biz.note.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.annotation.JsonFormat;
import tools.jackson.core.type.TypeReference;
import com.lemon.biz.content.entity.Chapter;
import com.lemon.biz.content.entity.ExamModule;
import com.lemon.biz.content.entity.Question;
import com.lemon.biz.content.entity.QuestionBank;
import com.lemon.biz.content.mapper.ChapterMapper;
import com.lemon.biz.content.mapper.ExamModuleMapper;
import com.lemon.biz.content.mapper.QuestionBankMapper;
import com.lemon.biz.content.mapper.QuestionMapper;
import com.lemon.biz.note.entity.QuestionNote;
import com.lemon.biz.note.mapper.QuestionNoteMapper;
import com.lemon.biz.user.entity.AppUser;
import com.lemon.biz.user.mapper.AppUserMapper;
import com.lemon.common.HtmlUtil;
import com.lemon.common.JsonUtil;
import com.lemon.common.PageQuery;
import com.lemon.common.PageResult;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 管理端：查看用户的题目笔记（私密笔记，用户端只有本人看得到），可删除。
 */
@Service
@RequiredArgsConstructor
public class NoteAdminService {

    private static final int STEM_PREVIEW = 60;
    /** 按用户筛选时最多匹配的用户数 */
    private static final int USER_MATCH_LIMIT = 500;
    private static final TypeReference<List<String>> IMAGES_TYPE = new TypeReference<>() {
    };

    private final QuestionNoteMapper mapper;
    private final QuestionMapper questionMapper;
    private final QuestionBankMapper bankMapper;
    private final ChapterMapper chapterMapper;
    private final ExamModuleMapper moduleMapper;
    private final AppUserMapper userMapper;

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class NoteQuery extends PageQuery {
        private Long moduleId;
        private Long bankId;
        /** 笔记内容（模糊） */
        private String keyword;
        /** 用户：ID / 手机号 / 用户名 / 昵称 */
        private String user;
        private Long userId;
        private Long questionId;
        /** 1 只看带图片的 */
        private Integer hasImage;
        /** 排序：created（添加时间，默认） / updated（修改时间） */
        private String sort;
    }

    public record UserBrief(Long id, String username, String phone, String nickname, String avatar, Integer status) {
    }

    /** questionExists=false：题目已被删除；stemText 为纯文本预览 */
    public record NoteVO(Long id, String content, List<String> images, UserBrief user,
                         Long moduleId, String moduleName, Long bankId, String bankName, String chapterName,
                         Long questionId, Integer questionType, String stemText, boolean questionExists,
                         @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt,
                         @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime updatedAt) {
    }

    public PageResult<NoteVO> page(NoteQuery q) {
        LambdaQueryWrapper<QuestionNote> w = Wrappers.<QuestionNote>lambdaQuery()
                .eq(q.getModuleId() != null, QuestionNote::getModuleId, q.getModuleId())
                .eq(q.getBankId() != null, QuestionNote::getBankId, q.getBankId())
                .eq(q.getUserId() != null, QuestionNote::getUserId, q.getUserId())
                .eq(q.getQuestionId() != null, QuestionNote::getQuestionId, q.getQuestionId())
                .like(StringUtils.hasText(q.getKeyword()), QuestionNote::getContent,
                        q.getKeyword() == null ? null : q.getKeyword().trim())
                .apply(Integer.valueOf(1).equals(q.getHasImage()), "images IS NOT NULL AND images <> '[]'");
        if (StringUtils.hasText(q.getUser())) {
            List<Long> userIds = matchUsers(q.getUser().trim());
            if (userIds.isEmpty()) {
                return new PageResult<>(List.of(), 0, q.getPageNum(), q.getPageSize());
            }
            w.in(QuestionNote::getUserId, userIds);
        }
        if ("updated".equals(q.getSort())) {
            w.orderByDesc(QuestionNote::getUpdatedAt);
        }
        w.orderByDesc(QuestionNote::getId);

        var page = mapper.selectPage(q.toPage(), w);
        List<QuestionNote> rows = page.getRecords();
        Map<Long, AppUser> users = byId(rows, QuestionNote::getUserId, userMapper::selectByIds, AppUser::getId);
        Map<Long, Question> questions = byId(rows, QuestionNote::getQuestionId, questionMapper::selectByIds, Question::getId);
        Map<Long, QuestionBank> banks = byId(rows, QuestionNote::getBankId, bankMapper::selectByIds, QuestionBank::getId);
        Map<Long, Chapter> chapters = byId(rows, QuestionNote::getChapterId, chapterMapper::selectByIds, Chapter::getId);
        Map<Long, String> modules = rows.isEmpty() ? Map.of() : moduleMapper.selectList(null).stream()
                .collect(Collectors.toMap(ExamModule::getId, ExamModule::getName, (a, b) -> a));

        return PageResult.of(page, n -> {
            AppUser u = users.get(n.getUserId());
            Question qu = questions.get(n.getQuestionId());
            QuestionBank b = banks.get(n.getBankId());
            Chapter c = chapters.get(n.getChapterId());
            return new NoteVO(n.getId(), n.getContent() == null ? "" : n.getContent(), images(n),
                    u == null ? new UserBrief(n.getUserId(), null, null, null, null, null)
                            : new UserBrief(u.getId(), u.getUsername(), u.getPhone(), u.getNickname(), u.getAvatar(), u.getStatus()),
                    n.getModuleId(), modules.get(n.getModuleId()), n.getBankId(), b == null ? null : b.getName(),
                    c == null ? null : c.getName(), n.getQuestionId(), qu == null ? null : qu.getType(),
                    qu == null ? null : preview(qu.getStem()), qu != null, n.getCreatedAt(), n.getUpdatedAt());
        });
    }

    public void delete(Collection<Long> ids) {
        if (ids != null && !ids.isEmpty()) {
            mapper.deleteByIds(ids);
        }
    }

    // ==================== 工具 ====================

    /** 纯数字：用户 ID / 手机号；其他：用户名 / 昵称（模糊） */
    private List<Long> matchUsers(String kw) {
        LambdaQueryWrapper<AppUser> w = Wrappers.<AppUser>lambdaQuery().select(AppUser::getId);
        if (kw.matches("\\d{1,18}")) {
            w.and(x -> x.eq(AppUser::getId, Long.parseLong(kw)).or().like(AppUser::getPhone, kw));
        } else {
            w.and(x -> x.like(AppUser::getUsername, kw.toLowerCase()).or().like(AppUser::getNickname, kw));
        }
        return userMapper.selectList(w.last("LIMIT " + USER_MATCH_LIMIT)).stream().map(AppUser::getId).toList();
    }

    private static <T> Map<Long, T> byId(List<QuestionNote> rows, Function<QuestionNote, Long> key,
                                         Function<Collection<Long>, List<T>> loader, Function<T, Long> id) {
        Set<Long> ids = rows.stream().map(key).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        return ids.isEmpty() ? Map.of() : loader.apply(ids).stream()
                .collect(Collectors.toMap(id, Function.identity(), (a, b) -> a));
    }

    private static List<String> images(QuestionNote n) {
        List<String> list = n.getImages() == null ? null : JsonUtil.parse(n.getImages(), IMAGES_TYPE);
        return list == null ? List.of() : list;
    }

    private static String preview(String html) {
        String text = HtmlUtil.htmlToText(html).replaceAll("\\s+", " ").strip();
        return text.length() > STEM_PREVIEW ? text.substring(0, STEM_PREVIEW) + "…" : text;
    }
}
