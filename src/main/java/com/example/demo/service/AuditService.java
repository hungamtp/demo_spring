package com.example.demo.service;

import com.example.demo.entity.AuditLog;
import com.example.demo.repository.AuditLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    /**
     * REQUIRES_NEW — always runs in its own independent transaction.
     *
     * Even if the caller's transaction rolls back (e.g. order creation fails),
     * this audit log will still be committed to the DB.
     *
     * Real use case: you always want to know what was attempted,
     * even if the operation ultimately failed.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuditLog log(String action, String entityType, Long entityId, String detail) {
        log.info("[REQUIRES_NEW] Writing audit log — independent transaction started");

        AuditLog auditLog = AuditLog.builder()
                .action(action)
                .entityType(entityType)
                .entityId(entityId)
                .detail(detail)
                .createdAt(LocalDateTime.now())
                .build();

        return auditLogRepository.save(auditLog);
    }

    /**
     * SUPPORTS — joins existing transaction if present, runs without one if not.
     *
     * Reading audit logs doesn't strictly need a transaction,
     * but it will participate if the caller already has one.
     */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public List<AuditLog> getAuditLogs(String entityType, Long entityId) {
        log.info("[SUPPORTS] Reading audit logs — joins tx if exists, no tx if called standalone");
        return auditLogRepository.findByEntityTypeAndEntityId(entityType, entityId);
    }

    /**
     * NOT_SUPPORTED — always runs without a transaction.
     * Suspends the caller's transaction if one exists.
     *
     * Use case: generating a report or calling an external API
     * that should never be part of a DB transaction.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public String generateAuditReport(String entityType, Long entityId) {
        log.info("[NOT_SUPPORTED] Generating report — no transaction, caller's tx suspended");
        List<AuditLog> logs = auditLogRepository.findByEntityTypeAndEntityId(entityType, entityId);
        return "Audit Report for " + entityType + " #" + entityId + ": " + logs.size() + " entries found.";
    }

    /**
     * NEVER — throws exception if called inside a transaction.
     *
     * Use case: enforcing that certain sensitive read operations
     * must never be wrapped in a transaction accidentally.
     */
    @Transactional(propagation = Propagation.NEVER)
    public List<AuditLog> getAllAuditLogsNoTx() {
        log.info("[NEVER] Fetching all audit logs — will throw if a transaction exists");
        return auditLogRepository.findAll();
    }
}
