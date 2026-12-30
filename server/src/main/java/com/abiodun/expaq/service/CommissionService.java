package com.abiodun.expaq.service;

import com.abiodun.expaq.dto.WithdrawalDTO;
import com.abiodun.expaq.model.Commission;
import com.abiodun.expaq.model.Withdrawal;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Commission on bookings and payouts to hosts.
 *
 * Rule: a booking's commission rate is the host's subscription plan rate
 * (Basic 10%, Premium 8%, Professional 6%, Enterprise 4%; no active plan = 10%).
 * Hosts are paid through withdrawals: a withdrawal claims all of a host's available
 * (PROCESSED, unclaimed) commissions, and an admin marks it paid or rejects it.
 */
public interface CommissionService {

    /** Create the commission for a COMPLETED booking. Fails if one already exists. */
    Commission processBookingCommission(UUID bookingId);

    /** Cancel the commission for a refunded booking, if it has not been paid out or withdrawn. */
    void cancelBookingCommission(UUID bookingId, String reason);

    /** The rate that applies to this host's bookings right now. */
    BigDecimal getCommissionRateForHost(UUID hostId);

    /** rate, commission, hostEarnings and bookingAmount for an amount charged by this host. */
    Map<String, BigDecimal> calculateCommission(BigDecimal bookingAmount, UUID hostId);

    /** Rate per subscription plan, keyed by plan name (BASIC, PREMIUM, ...). */
    Map<String, BigDecimal> getCommissionRates();

    Map<String, Object> getHostCommissionSummary(UUID hostId);

    Map<String, Object> getPlatformCommissionSummary(String period);

    Map<String, Object> getCommissionAnalytics(String period);

    Map<String, Object> getHostEarnings(UUID hostId, String period);

    /** Claim all of the host's available earnings in one withdrawal. */
    WithdrawalDTO createWithdrawalRequest(UUID hostId, String method, String details);

    List<WithdrawalDTO> getHostWithdrawals(UUID hostId);

    /** All withdrawals for admins, optionally filtered by status. */
    List<WithdrawalDTO> getWithdrawals(Withdrawal.WithdrawalStatus status);

    /** Admin has sent the money: the withdrawal and its commissions become paid. */
    WithdrawalDTO markWithdrawalPaid(UUID withdrawalId, String paymentReference);

    /** Admin refuses the withdrawal: its commissions become available again. */
    WithdrawalDTO rejectWithdrawal(UUID withdrawalId, String reason);

    List<Commission> getOverdueCommissions(int daysCutoff);

    void disputeCommission(UUID commissionId, String reason);

    void resolveDisputedCommission(UUID commissionId, String resolution);
}
