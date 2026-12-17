package com.lemon.biz.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lemon.biz.ai.entity.AiAnalysis;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AiAnalysisMapper extends BaseMapper<AiAnalysis> {

    /** 查看次数 +1（不改 updated_at：它表示内容最后修改时间） */
    @Update("UPDATE ai_analysis SET view_count = view_count + 1, updated_at = updated_at WHERE question_id = #{questionId}")
    void incrementView(@Param("questionId") Long questionId);
}
