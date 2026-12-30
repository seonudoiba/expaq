package com.abiodun.expaq.dto;

import com.abiodun.expaq.model.Commission;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** API view of a commission. Never exposes the User or Booking entities. */
public record CommissionDTO(
        UUID id,
        UUID bookingId,
        UUID hostId,
        String hostName,
        UUID activityId,
        String activityTitle,
        BigDecimal bookingAmount,
        BigDecimal commissionRate,
        BigDecimal commissionAmount,
        BigDecimal hostEarnings,
        Commission.CommissionStatus status,
        UUID withdrawalId,
        LocalDateTime processedAt,
        LocalDateTime paidOutAt,
        LocalDateTime createdAt
) {
    public static CommissionDTO from(Commission c) {
        return new CommissionDTO(
                c.getId(),
                c.getBooking() != null ? c.getBooking().getId() : null,
                c.getHost() != null ? c.getHost().getId() : null,
                c.getHost() != null ? fullName(c.getHost().getFirstName(), c.getHost().getLastName()) : null,
                c.getActivity() != null ? c.getActivity().getId() : null,
                c.getActivity() != null ? c.getActivity().getTitle() : null,
                c.getBookingAmount(),
                c.getCommissionRate(),
                c.getCommissionAmount(),
                c.getHostEarnings(),
                c.getStatus(),
                c.getWithdrawal() != null ? c.getWithdrawal().getId() : null,
                c.getProcessedAt(),
                c.getPaidOutAt(),
                c.getCreatedAt()
        );
    }

    static String fullName(String first, String last) {
        String name = ((first != null ? first : "") + " " + (last != null ? last : "")).trim();
        return name.isEmpty() ? null : name;
    }
}
