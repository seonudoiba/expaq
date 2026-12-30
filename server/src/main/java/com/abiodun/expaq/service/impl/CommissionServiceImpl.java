package com.abiodun.expaq.service.impl;

import com.abiodun.expaq.dto.WithdrawalDTO;
import com.abiodun.expaq.model.Booking;
import com.abiodun.expaq.model.Commission;
import com.abiodun.expaq.model.Subscription;
import com.abiodun.expaq.model.User;
import com.abiodun.expaq.model.Withdrawal;
import com.abiodun.expaq.repository.BookingRepository;
import com.abiodun.expaq.repository.CommissionRepository;
import com.abiodun.expaq.repository.SubscriptionRepository;
import com.abiodun.expaq.repository.UserRepository;
import com.abiodun.expaq.repository.WithdrawalRepository;
import com.abiodun.expaq.service.CommissionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class CommissionServiceImpl implements CommissionService {

    /** Rate when a host has no active subscription (same as the Basic plan). */
    static final BigDecimal DEFAULT_RATE = new BigDecimal("0.10");

    private final CommissionRepository commissionRepository;
    private final BookingRepository bookingRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final WithdrawalRepository withdrawalRepository;
    private final UserRepository userRepository;
    private final UserNotifier notifier;

    // ---------------------------------------------------------------- rates

    /** Commission rate for each plan. Kept in sync with Subscription.getCommissionRate(). */
    static BigDecimal rateForPlan(Subscription.PlanType plan) {
        return switch (plan) {
            case BASIC -> new BigDecimal("0.10");
            case PREMIUM -> new BigDecimal("0.08");
            case PROFESSIONAL -> new BigDecimal("0.06");
            case ENTERPRISE -> new BigDecimal("0.04");
        };
    }

    private Optional<Subscription> activeSubscription(UUID hostId) {
        return subscriptionRepository.findActiveSubscriptionByUserId(hostId, LocalDateTime.now());
    }

    @Override
    public BigDecimal getCommissionRateForHost(UUID hostId) {
        return activeSubscription(hostId)
                .map(s -> rateForPlan(s.getPlanType()))
                .orElse(DEFAULT_RATE);
    }

    @Override
    public Map<String, BigDecimal> calculateCommission(BigDecimal bookingAmount, UUID hostId) {
        if (bookingAmount == null || bookingAmount.signum() < 0) {
            throw new IllegalArgumentException("Booking amount must be zero or more");
        }
        BigDecimal rate = getCommissionRateForHost(hostId);
        BigDecimal commission = bookingAmount.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        BigDecimal hostEarnings = bookingAmount.subtract(commission).setScale(2, RoundingMode.HALF_UP);

        Map<String, BigDecimal> result = new HashMap<>();
        result.put("rate", rate);
        result.put("commission", commission);
        result.put("hostEarnings", hostEarnings);
        result.put("bookingAmount", bookingAmount);
        return result;
    }

    @Override
    public Map<String, BigDecimal> getCommissionRates() {
        Map<String, BigDecimal> rates = new LinkedHashMap<>();
        for (Subscription.PlanType plan : Subscription.PlanType.values()) {
            rates.put(plan.name(), rateForPlan(plan));
        }
        return rates;
    }

    // ---------------------------------------------------------- commissions

    @Override
    @Transactional
    public Commission processBookingCommission(UUID bookingId) {
        if (commissionRepository.existsByBookingId(bookingId)) {
            throw new IllegalStateException("Commission already exists for booking: " + bookingId);
        }
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found: " + bookingId));
        if (booking.getStatus() != Booking.BookingStatus.COMPLETED) {
            throw new IllegalStateException("Cannot process commission for a booking that is not completed");
        }

        User host = booking.getActivity().getHost();
        Map<String, BigDecimal> calc = calculateCommission(booking.getTotalPrice(), host.getId());

        Commission commission = new Commission();
        commission.setBooking(booking);
        commission.setHost(host);
        commission.setActivity(booking.getActivity());
        commission.setBookingAmount(booking.getTotalPrice());
        commission.setCommissionRate(calc.get("rate"));
        commission.setCommissionAmount(calc.get("commission"));
        commission.setHostEarnings(calc.get("hostEarnings"));
        commission.markAsProcessed();

        commission = commissionRepository.save(commission);
        log.info("Commission {} created for booking {} at rate {}", commission.getId(), bookingId, calc.get("rate"));
        notifier.earningsAvailable(commission);
        return commission;
    }

    @Override
    @Transactional
    public void cancelBookingCommission(UUID bookingId, String reason) {
        commissionRepository.findByBookingId(bookingId).ifPresent(commission -> {
            if (commission.isPaid() || commission.getWithdrawal() != null) {
                // Money already left or is about to; an admin has to settle this by hand.
                commission.putOnHold();
                commission.setNotes(appendNote(commission.getNotes(), "Booking refunded after payout: " + reason));
                log.warn("Commission {} put on hold: booking {} refunded after withdrawal or payout", commission.getId(), bookingId);
            } else {
                commission.markAsCancelled();
                commission.setNotes(appendNote(commission.getNotes(), "Booking refunded: " + reason));
            }
            commissionRepository.save(commission);
        });
    }

    @Override
    public List<Commission> getOverdueCommissions(int daysCutoff) {
        return commissionRepository.findOverdueCommissions(LocalDateTime.now().minusDays(daysCutoff));
    }

    @Override
    @Transactional
    public void disputeCommission(UUID commissionId, String reason) {
        Commission commission = findCommission(commissionId);
        if (commission.getWithdrawal() != null || commission.isPaid()) {
            throw new IllegalStateException("Cannot dispute a commission that is withdrawn or paid out");
        }
        commission.markAsDisputed();
        commission.setNotes(appendNote(commission.getNotes(), "Disputed: " + reason));
        commissionRepository.save(commission);
    }

    @Override
    @Transactional
    public void resolveDisputedCommission(UUID commissionId, String resolution) {
        Commission commission = findCommission(commissionId);
        if (commission.getStatus() != Commission.CommissionStatus.DISPUTED) {
            throw new IllegalStateException("Commission is not in disputed status");
        }
        commission.setStatus(Commission.CommissionStatus.PROCESSED);
        commission.setNotes(appendNote(commission.getNotes(), "Resolution: " + resolution));
        commissionRepository.save(commission);
    }

    // ------------------------------------------------------------ summaries

    @Override
    public Map<String, Object> getHostCommissionSummary(UUID hostId) {
        BigDecimal available = orZero(commissionRepository.sumAvailableHostEarnings(hostId));
        BigDecimal processed = orZero(commissionRepository.sumHostEarningsByStatus(hostId, Commission.CommissionStatus.PROCESSED));
        BigDecimal paidOut = orZero(commissionRepository.sumHostEarningsByStatus(hostId, Commission.CommissionStatus.PAID_OUT));

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("availableBalance", available);
        // processed earnings already claimed by a pending withdrawal
        summary.put("pendingWithdrawal", processed.subtract(available));
        summary.put("paidOutEarnings", paidOut);
        summary.put("totalEarnings", processed.add(paidOut));
        summary.put("totalCommissions", commissionRepository.countByHostId(hostId));
        summary.put("paidCommissions", commissionRepository.countByHostIdAndStatus(hostId, Commission.CommissionStatus.PAID_OUT));
        summary.put("hasPendingWithdrawal", withdrawalRepository.existsByHostIdAndStatus(hostId, Withdrawal.WithdrawalStatus.PENDING));

        Optional<Subscription> sub = activeSubscription(hostId);
        summary.put("plan", sub.map(s -> s.getPlanType().name()).orElse(Subscription.PlanType.BASIC.name()));
        summary.put("planName", sub.map(s -> s.getPlanType().getDisplayName()).orElse(Subscription.PlanType.BASIC.getDisplayName()));
        summary.put("commissionRate", getCommissionRateForHost(hostId));
        return summary;
    }

    @Override
    public Map<String, Object> getPlatformCommissionSummary(String period) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalCommission", orZero(commissionRepository.sumTotalPlatformCommission()));
        for (Commission.CommissionStatus status : Commission.CommissionStatus.values()) {
            String key = status.name().toLowerCase();
            summary.put(key + "Commission", orZero(commissionRepository.sumPlatformCommissionByStatus(status)));
            summary.put(key + "Count", commissionRepository.countByStatus(status));
        }
        summary.put("pendingWithdrawals",
                withdrawalRepository.findByStatusOrderByRequestedAtAsc(Withdrawal.WithdrawalStatus.PENDING).size());
        if ("monthly".equals(period)) {
            summary.put("monthlyAnalytics", monthly(commissionRepository.getMonthlyCommissionAnalytics(LocalDateTime.now().minusMonths(6))));
        }
        return summary;
    }

    @Override
    public Map<String, Object> getCommissionAnalytics(String period) {
        Map<String, Object> analytics = new LinkedHashMap<>();
        List<Object[]> stats = commissionRepository.getCommissionStatistics();
        if (!stats.isEmpty()) {
            Object[] stat = stats.get(0);
            analytics.put("totalCommissions", stat[0]);
            analytics.put("totalCommissionAmount", stat[1]);
            analytics.put("totalHostEarnings", stat[2]);
            analytics.put("averageCommissionRate", stat[3]);
        }

        // The query returns User entities; expose only ids and names.
        List<Map<String, Object>> topHosts = new ArrayList<>();
        for (Object[] row : commissionRepository.getTopEarningHosts(PageRequest.of(0, 10))) {
            User host = (User) row[0];
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("hostId", host.getId());
            entry.put("hostName", ((host.getFirstName() != null ? host.getFirstName() : "") + " "
                    + (host.getLastName() != null ? host.getLastName() : "")).trim());
            entry.put("totalEarnings", row[1]);
            entry.put("commissionCount", row[2]);
            topHosts.add(entry);
        }
        analytics.put("topEarningHosts", topHosts);

        if ("monthly".equals(period)) {
            analytics.put("monthlyData", monthly(commissionRepository.getMonthlyCommissionAnalytics(LocalDateTime.now().minusYears(1))));
        }
        return analytics;
    }

    @Override
    public Map<String, Object> getHostEarnings(UUID hostId, String period) {
        Map<String, Object> earnings = new LinkedHashMap<>();
        List<Object[]> metrics = commissionRepository.getHostPerformanceMetrics(hostId);
        if (!metrics.isEmpty()) {
            Object[] metric = metrics.get(0);
            earnings.put("totalCommissions", metric[1]);
            earnings.put("totalEarnings", metric[2]);
            earnings.put("averageCommissionRate", metric[3]);
            earnings.put("lastCommissionDate", metric[4]);
        }
        BigDecimal periodEarnings = commissionRepository.sumHostEarningsByDateRange(hostId, startDate(period), LocalDateTime.now());
        earnings.put("periodEarnings", orZero(periodEarnings));
        earnings.put("period", period != null ? period : "month");
        return earnings;
    }

    // ---------------------------------------------------------- withdrawals

    @Override
    @Transactional
    public WithdrawalDTO createWithdrawalRequest(UUID hostId, String method, String details) {
        if (method == null || method.isBlank()) {
            throw new IllegalArgumentException("Payout method is required");
        }
        if (details == null || details.isBlank()) {
            throw new IllegalArgumentException("Payout account details are required");
        }
        if (withdrawalRepository.existsByHostIdAndStatus(hostId, Withdrawal.WithdrawalStatus.PENDING)) {
            throw new IllegalStateException("You already have a withdrawal waiting to be paid");
        }
        List<Commission> available = commissionRepository.findAvailableForWithdrawal(hostId);
        BigDecimal amount = available.stream()
                .map(Commission::getHostEarnings)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (amount.signum() <= 0) {
            throw new IllegalStateException("No earnings available to withdraw");
        }
        User host = userRepository.findById(hostId)
                .orElseThrow(() -> new IllegalArgumentException("Host not found: " + hostId));

        Withdrawal withdrawal = new Withdrawal();
        withdrawal.setHost(host);
        withdrawal.setAmount(amount);
        withdrawal.setMethod(method.trim());
        withdrawal.setDetails(details.trim());
        withdrawal.setStatus(Withdrawal.WithdrawalStatus.PENDING);
        withdrawal = withdrawalRepository.save(withdrawal);

        for (Commission c : available) {
            c.setWithdrawal(withdrawal);
        }
        commissionRepository.saveAll(available);

        log.info("Withdrawal {} requested by host {} for {} ({} commissions)", withdrawal.getId(), hostId, amount, available.size());
        return WithdrawalDTO.from(withdrawal, available.size());
    }

    @Override
    public List<WithdrawalDTO> getHostWithdrawals(UUID hostId) {
        return withdrawalRepository.findByHostIdOrderByRequestedAtDesc(hostId).stream()
                .map(this::toDto)
                .toList();
    }

    @Override
    public List<WithdrawalDTO> getWithdrawals(Withdrawal.WithdrawalStatus status) {
        List<Withdrawal> list = status != null
                ? withdrawalRepository.findByStatusOrderByRequestedAtAsc(status)
                : withdrawalRepository.findAllByOrderByRequestedAtDesc();
        return list.stream().map(this::toDto).toList();
    }

    @Override
    @Transactional
    public WithdrawalDTO markWithdrawalPaid(UUID withdrawalId, String paymentReference) {
        if (paymentReference == null || paymentReference.isBlank()) {
            throw new IllegalArgumentException("Transfer reference is required");
        }
        Withdrawal withdrawal = pendingWithdrawal(withdrawalId);
        LocalDateTime now = LocalDateTime.now();
        withdrawal.setStatus(Withdrawal.WithdrawalStatus.PAID);
        withdrawal.setPaymentReference(paymentReference.trim());
        withdrawal.setProcessedAt(now);
        withdrawalRepository.save(withdrawal);

        List<Commission> commissions = commissionRepository.findByWithdrawalId(withdrawalId);
        for (Commission c : commissions) {
            c.markAsPaidOut();
            c.setPaymentReference(paymentReference.trim());
        }
        commissionRepository.saveAll(commissions);

        log.info("Withdrawal {} paid, reference {}", withdrawalId, paymentReference);
        notifier.withdrawalPaid(withdrawal);
        return WithdrawalDTO.from(withdrawal, commissions.size());
    }

    @Override
    @Transactional
    public WithdrawalDTO rejectWithdrawal(UUID withdrawalId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A reason is required to reject a withdrawal");
        }
        Withdrawal withdrawal = pendingWithdrawal(withdrawalId);
        withdrawal.setStatus(Withdrawal.WithdrawalStatus.REJECTED);
        withdrawal.setAdminNote(reason.trim());
        withdrawal.setProcessedAt(LocalDateTime.now());
        withdrawalRepository.save(withdrawal);

        List<Commission> commissions = commissionRepository.findByWithdrawalId(withdrawalId);
        for (Commission c : commissions) {
            c.setWithdrawal(null);
        }
        commissionRepository.saveAll(commissions);

        log.info("Withdrawal {} rejected: {}", withdrawalId, reason);
        notifier.withdrawalRejected(withdrawal);
        return WithdrawalDTO.from(withdrawal, 0);
    }

    // -------------------------------------------------------------- helpers

    private Withdrawal pendingWithdrawal(UUID withdrawalId) {
        Withdrawal withdrawal = withdrawalRepository.findById(withdrawalId)
                .orElseThrow(() -> new IllegalArgumentException("Withdrawal not found: " + withdrawalId));
        if (withdrawal.getStatus() != Withdrawal.WithdrawalStatus.PENDING) {
            throw new IllegalStateException("Withdrawal is already " + withdrawal.getStatus().name().toLowerCase());
        }
        return withdrawal;
    }

    private WithdrawalDTO toDto(Withdrawal w) {
        return WithdrawalDTO.from(w, commissionRepository.findByWithdrawalId(w.getId()).size());
    }

    private Commission findCommission(UUID commissionId) {
        return commissionRepository.findById(commissionId)
                .orElseThrow(() -> new IllegalArgumentException("Commission not found: " + commissionId));
    }

    private static List<Map<String, Object>> monthly(List<Object[]> rows) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object[] r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("year", r[0]);
            m.put("month", r[1]);
            m.put("totalCommission", r[2]);
            m.put("totalHostEarnings", r[3]);
            m.put("count", r[4]);
            out.add(m);
        }
        return out;
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private static String appendNote(String existing, String note) {
        return existing == null || existing.isBlank() ? note : existing + " | " + note;
    }

    private static LocalDateTime startDate(String period) {
        return switch (period != null ? period.toLowerCase() : "month") {
            case "week" -> LocalDateTime.now().minusWeeks(1);
            case "year" -> LocalDateTime.now().minusYears(1);
            default -> LocalDateTime.now().minusMonths(1);
        };
    }
}
