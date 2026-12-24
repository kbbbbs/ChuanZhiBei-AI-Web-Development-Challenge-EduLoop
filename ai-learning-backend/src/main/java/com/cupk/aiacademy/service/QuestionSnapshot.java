package com.cupk.aiacademy.service;

import com.cupk.aiacademy.common.QuestionType;
import com.cupk.aiacademy.dto.QuestionResponseDTO;
import com.cupk.aiacademy.pojo.Question;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

/** Server-only format shared with existing individual answer snapshots. */
record QuestionSnapshot(QuestionType questionType, String stem, List<SnapshotOption> options,
                        String analysis, BigDecimal maxScore, List<String> correctAnswers,
                        Integer sortOrder, boolean requiredAnswer) {
    static QuestionSnapshot capture(QuestionService bank, Question question, BigDecimal score, int order, boolean required) {
        return new QuestionSnapshot(QuestionType.fromStorageValue(question.getQuestionType()), question.getTitle(),
            bank.parseOptions(question).stream()
                .sorted(Comparator.comparing(QuestionResponseDTO.OptionResponse::getSortOrder))
                .map(option -> new SnapshotOption(option.getOptionKey(), option.getOptionContent(), option.getSortOrder()))
                .toList(), question.getAnalysis(), score, bank.parseAnswers(question).stream()
                .sorted(Comparator.comparing(QuestionResponseDTO.AnswerResponse::getSortOrder))
                .map(QuestionResponseDTO.AnswerResponse::getAnswerContent).toList(), order, required);
    }

    QuestionSnapshot arranged(BigDecimal score, int order, boolean required) {
        return new QuestionSnapshot(questionType, stem, options, analysis, score, correctAnswers, order, required);
    }
}

record SnapshotOption(String optionKey, String optionContent, Integer sortOrder) {}
