package com.abiodun.expaq.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.GenericGenerator;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A host's request to be paid their available earnings.
 * A withdrawal claims every PROCESSED commission the host has that is not already
 * claimed by another withdrawal; its amount is the sum of their host earnings.
 */
@Entity
@Table(name = "withdrawals")
@Getter
@Setter
@NoArgsConstructor
public class Withdrawal {

    @Id
    @GeneratedValue(generator = "UUID")
    @GenericGenerator(name = "UUID", strategy = "org.hibernate.id.UUIDGenerator")
    @Column(updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "host_id", nullable = false)
    private User host;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    /** How the host wants to be paid, e.g. BANK_TRANSFER. */
    @Column(nullable = false)
    private String method;

    /** Account details for the payout (bank name, account number, account name). */
    @Column(length = 1000)
    private String details;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private WithdrawalStatus status = WithdrawalStatus.PENDING;

    /** Transfer reference recorded by the admin who paid it, or the rejection reason. */
    @Column(name = "admin_note", length = 1000)
    private String adminNote;

    @Column(name = "payment_reference")
    private String paymentReference;

    @Column(name = "requested_at", nullable = false)
    private LocalDateTime requestedAt;

    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @PrePersist
    protected void onCreate() {
        if (requestedAt == null) {
            requestedAt = LocalDateTime.now();
        }
    }

    public enum WithdrawalStatus {
        PENDING,   // waiting for an admin to pay it
        PAID,      // admin sent the money; its commissions are PAID_OUT
        REJECTED   // admin refused it; its commissions are available again
    }
}
