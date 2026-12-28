package com.springboot.api.expensetracker.social;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MessageReportRepository extends JpaRepository<MessageReport, Long> {

    boolean existsByMessageIdAndReporterId(Long messageId, Long reporterId);
}
