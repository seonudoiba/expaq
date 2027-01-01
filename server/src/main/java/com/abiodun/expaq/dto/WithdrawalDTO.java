package com.abiodun.expaq.dto;

import com.abiodun.expaq.model.Withdrawal;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record WithdrawalDTO(
        UUID id,
        UUID hostId,
        String hostName,
        String hostEmail,
        BigDecimal amount,
        String method,
        String details,
        Withdrawal.WithdrawalStatus status,
        String adminNote,
        String paymentReference,
        int commissionCount,
        LocalDateTime requestedAt,
        LocalDateTime processedAt
) {
    public static WithdrawalDTO from(Withdrawal w, int commissionCount) {
        return new WithdrawalDTO(
                w.getId(),
                w.getHost() != null ? w.getHost().getId() : null,
                w.getHost() != null ? CommissionDTO.fullName(w.getHost().getFirstName(), w.getHost().getLastName()) : null,
                w.getHost() != null ? w.getHost().getEmail() : null,
                w.getAmount(),
                w.getMethod(),
                w.getDetails(),
                w.getStatus(),
                w.getAdminNote(),
                w.getPaymentReference(),
                commissionCount,
                w.getRequestedAt(),
                w.getProcessedAt()
        );
    }
}
