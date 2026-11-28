package com.onerty.yeogi.admin.term;

import com.onerty.yeogi.admin.term.dto.RegisterTermRequest;
import com.onerty.yeogi.admin.term.dto.TermResponse;
import com.onerty.yeogi.admin.term.dto.UpdateTermRequest;
import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.term.Term;
import jakarta.persistence.OptimisticLockException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TermService {

    private final TermRepository termRepository;

    public TermResponse registerTerm(RegisterTermRequest createTermRequest) {

        if (termRepository.existsByTitle(createTermRequest.title())) {
            throw new YeogiException(ErrorType.ALREADY_EXIST_TERM);
        }

        Term term = Term.builder()
                .title(createTermRequest.title())
                .isRequired(createTermRequest.isRequired())
                .content(createTermRequest.content())
                .version(1)
                .build();

        try {
            return TermResponse.from(termRepository.save(term));
        } catch (DataIntegrityViolationException e) {
            // 같은 약관을 동시에 처음 등록하면 (title, version=1) 고유 제약(#72)이 한쪽을 막습니다.
            throw new YeogiException(ErrorType.ALREADY_EXIST_TERM);
        }
    }

    public TermResponse updateTermContent(UpdateTermRequest updateTermRequest) {

        Term latestTerm = termRepository.findTopByTitleOrderByVersionDesc(updateTermRequest.title())
                .orElseThrow(() -> new YeogiException(ErrorType.TERM_NOT_FOUND));

        Term newTermVersion = Term.builder()
                .title(latestTerm.getTitle())
                .isRequired(latestTerm.isRequired())
                .content(updateTermRequest.content())
                .version(latestTerm.getVersion() + 1)
                .build();

        try {
            return TermResponse.from(termRepository.save(newTermVersion));
        } catch (OptimisticLockException | DataIntegrityViolationException e) {
            // 동시 수정: 두 요청이 같은 다음 버전을 계산하면 (title, version) 고유 제약(#72)이 나중 쪽을 막습니다.
            throw new YeogiException(ErrorType.TERM_CONFLICT);
        }
    }
}