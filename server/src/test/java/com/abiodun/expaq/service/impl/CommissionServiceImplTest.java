package com.abiodun.expaq.service.impl;

import com.abiodun.expaq.dto.WithdrawalDTO;
import com.abiodun.expaq.model.*;
import com.abiodun.expaq.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.abiodun.expaq.support.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CommissionServiceImplTest {

    @Mock CommissionRepository commissionRepository;
    @Mock BookingRepository bookingRepository;
    @Mock SubscriptionRepository subscriptionRepository;
    @Mock WithdrawalRepository withdrawalRepository;
    @Mock UserRepository userRepository;
    @Mock UserNotifier notifier;
    @InjectMocks CommissionServiceImpl service;

    User host;
    User seeker;
    Activity activity;

    @BeforeEach
    void setUp() {
        host = user("Ada");
        seeker = user("Tunde");
        activity = activity(host, "15000.00", 10);
    }

    private void hostPlan(Subscription.PlanType plan) {
        when(subscriptionRepository.findActiveSubscriptionByUserId(eq(host.getId()), any()))
                .thenReturn(Optional.of(subscription(host, plan)));
    }

    private void hostHasNoPlan() {
        when(subscriptionRepository.findActiveSubscriptionByUserId(eq(host.getId()), any()))
                .thenReturn(Optional.empty());
    }

    @Nested
    class Rates {
        @Test
        void hostWithoutPlanPaysTenPercent() {
            hostHasNoPlan();
            assertThat(service.getCommissionRateForHost(host.getId())).isEqualByComparingTo("0.10");
        }

        @Test
        void eachPlanHasItsOwnRate() {
            hostPlan(Subscription.PlanType.BASIC);
            assertThat(service.getCommissionRateForHost(host.getId())).isEqualByComparingTo("0.10");
            hostPlan(Subscription.PlanType.PREMIUM);
            assertThat(service.getCommissionRateForHost(host.getId())).isEqualByComparingTo("0.08");
            hostPlan(Subscription.PlanType.PROFESSIONAL);
            assertThat(service.getCommissionRateForHost(host.getId())).isEqualByComparingTo("0.06");
            hostPlan(Subscription.PlanType.ENTERPRISE);
            assertThat(service.getCommissionRateForHost(host.getId())).isEqualByComparingTo("0.04");
        }

        @Test
        void planRatesMatchTheSubscriptionModel() {
            for (Subscription.PlanType plan : Subscription.PlanType.values()) {
                Subscription s = subscription(host, plan);
                assertThat(CommissionServiceImpl.rateForPlan(plan))
                        .as(plan.name())
                        .isEqualByComparingTo(s.getCommissionRate());
            }
        }

        @Test
        void calculationRoundsToKoboAndSplitsTheWholeAmount() {
            hostPlan(Subscription.PlanType.PROFESSIONAL);
            Map<String, BigDecimal> calc = service.calculateCommission(new BigDecimal("12345.67"), host.getId());
            assertThat(calc.get("commission")).isEqualByComparingTo("740.74");   // 6% of 12,345.67 = 740.7402
            assertThat(calc.get("hostEarnings")).isEqualByComparingTo("11604.93");
            assertThat(calc.get("commission").add(calc.get("hostEarnings"))).isEqualByComparingTo("12345.67");
        }

        @Test
        void negativeAmountIsRejected() {
            assertThatThrownBy(() -> service.calculateCommission(new BigDecimal("-1"), host.getId()))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void ratesAreListedPerPlan() {
            assertThat(service.getCommissionRates())
                    .containsOnlyKeys("BASIC", "PREMIUM", "PROFESSIONAL", "ENTERPRISE");
        }
    }

    @Nested
    class ProcessBookingCommission {
        @Test
        void completedBookingGetsCommissionAtTheHostsPlanRate() {
            Booking booking = booking(activity, seeker, 2, Booking.BookingStatus.COMPLETED); // 30,000
            when(commissionRepository.existsByBookingId(booking.getId())).thenReturn(false);
            when(bookingRepository.findById(booking.getId())).thenReturn(Optional.of(booking));
            when(commissionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
            hostPlan(Subscription.PlanType.PREMIUM);

            Commission c = service.processBookingCommission(booking.getId());

            assertThat(c.getCommissionRate()).isEqualByComparingTo("0.08");
            assertThat(c.getCommissionAmount()).isEqualByComparingTo("2400.00");
            assertThat(c.getHostEarnings()).isEqualByComparingTo("27600.00");
            assertThat(c.getHost()).isSameAs(host);
            assertThat(c.getStatus()).isEqualTo(Commission.CommissionStatus.PROCESSED);
            assertThat(c.getProcessedAt()).isNotNull();
            verify(notifier).earningsAvailable(c);
        }

        @Test
        void bookingThatIsNotCompletedIsRejected() {
            Booking booking = booking(activity, seeker, 1, Booking.BookingStatus.CONFIRMED);
            when(commissionRepository.existsByBookingId(booking.getId())).thenReturn(false);
            when(bookingRepository.findById(booking.getId())).thenReturn(Optional.of(booking));

            assertThatThrownBy(() -> service.processBookingCommission(booking.getId()))
                    .isInstanceOf(IllegalStateException.class);
            verify(commissionRepository, never()).save(any());
        }

        @Test
        void secondCommissionForTheSameBookingIsRejected() {
            UUID bookingId = UUID.randomUUID();
            when(commissionRepository.existsByBookingId(bookingId)).thenReturn(true);

            assertThatThrownBy(() -> service.processBookingCommission(bookingId))
                    .isInstanceOf(IllegalStateException.class);
            verify(commissionRepository, never()).save(any());
        }
    }

    @Nested
    class Withdrawals {
        Commission c1;
        Commission c2;

        @BeforeEach
        void twoAvailableCommissions() {
            c1 = commission(host, booking(activity, seeker, 1, Booking.BookingStatus.COMPLETED), "13500.00");
            c2 = commission(host, booking(activity, seeker, 2, Booking.BookingStatus.COMPLETED), "27000.00");
        }

        @Test
        void withdrawalClaimsAllAvailableEarnings() {
            when(withdrawalRepository.existsByHostIdAndStatus(host.getId(), Withdrawal.WithdrawalStatus.PENDING)).thenReturn(false);
            when(commissionRepository.findAvailableForWithdrawal(host.getId())).thenReturn(List.of(c1, c2));
            when(userRepository.findById(host.getId())).thenReturn(Optional.of(host));
            when(withdrawalRepository.save(any())).thenAnswer(inv -> {
                Withdrawal w = inv.getArgument(0);
                w.setId(UUID.randomUUID());
                return w;
            });

            WithdrawalDTO dto = service.createWithdrawalRequest(host.getId(), "BANK_TRANSFER", "GTBank 0123456789 Ada Test");

            assertThat(dto.amount()).isEqualByComparingTo("40500.00");
            assertThat(dto.status()).isEqualTo(Withdrawal.WithdrawalStatus.PENDING);
            assertThat(dto.commissionCount()).isEqualTo(2);
            assertThat(c1.getWithdrawal()).isNotNull();
            assertThat(c2.getWithdrawal()).isSameAs(c1.getWithdrawal());
            verify(commissionRepository).saveAll(List.of(c1, c2));
        }

        @Test
        void nothingToWithdrawIsRejected() {
            when(withdrawalRepository.existsByHostIdAndStatus(host.getId(), Withdrawal.WithdrawalStatus.PENDING)).thenReturn(false);
            when(commissionRepository.findAvailableForWithdrawal(host.getId())).thenReturn(List.of());

            assertThatThrownBy(() -> service.createWithdrawalRequest(host.getId(), "BANK_TRANSFER", "details"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("No earnings");
            verify(withdrawalRepository, never()).save(any());
        }

        @Test
        void onlyOnePendingWithdrawalAtATime() {
            when(withdrawalRepository.existsByHostIdAndStatus(host.getId(), Withdrawal.WithdrawalStatus.PENDING)).thenReturn(true);

            assertThatThrownBy(() -> service.createWithdrawalRequest(host.getId(), "BANK_TRANSFER", "details"))
                    .isInstanceOf(IllegalStateException.class);
            verify(withdrawalRepository, never()).save(any());
        }

        @Test
        void accountDetailsAreRequired() {
            assertThatThrownBy(() -> service.createWithdrawalRequest(host.getId(), "BANK_TRANSFER", "  "))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.createWithdrawalRequest(host.getId(), null, "details"))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        private Withdrawal pendingWithdrawalFor(Commission... commissions) {
            Withdrawal w = new Withdrawal();
            w.setId(UUID.randomUUID());
            w.setHost(host);
            w.setAmount(new BigDecimal("40500.00"));
            w.setMethod("BANK_TRANSFER");
            w.setStatus(Withdrawal.WithdrawalStatus.PENDING);
            for (Commission c : commissions) {
                c.setWithdrawal(w);
            }
            when(withdrawalRepository.findById(w.getId())).thenReturn(Optional.of(w));
            return w;
        }

        @Test
        void payingAWithdrawalPaysOutItsCommissions() {
            Withdrawal w = pendingWithdrawalFor(c1, c2);
            when(commissionRepository.findByWithdrawalId(w.getId())).thenReturn(List.of(c1, c2));

            WithdrawalDTO dto = service.markWithdrawalPaid(w.getId(), "TRF-2026-001");

            assertThat(dto.status()).isEqualTo(Withdrawal.WithdrawalStatus.PAID);
            assertThat(w.getPaymentReference()).isEqualTo("TRF-2026-001");
            assertThat(w.getProcessedAt()).isNotNull();
            assertThat(c1.getStatus()).isEqualTo(Commission.CommissionStatus.PAID_OUT);
            assertThat(c2.getStatus()).isEqualTo(Commission.CommissionStatus.PAID_OUT);
            assertThat(c1.getPaidOutAt()).isNotNull();
            verify(notifier).withdrawalPaid(w);
        }

        @Test
        void payingNeedsATransferReference() {
            assertThatThrownBy(() -> service.markWithdrawalPaid(UUID.randomUUID(), " "))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void aWithdrawalCannotBePaidTwice() {
            Withdrawal w = pendingWithdrawalFor(c1);
            w.setStatus(Withdrawal.WithdrawalStatus.PAID);

            assertThatThrownBy(() -> service.markWithdrawalPaid(w.getId(), "TRF-2"))
                    .isInstanceOf(IllegalStateException.class);
            verify(commissionRepository, never()).saveAll(any());
        }

        @Test
        void rejectingAWithdrawalReleasesItsCommissions() {
            Withdrawal w = pendingWithdrawalFor(c1, c2);
            when(commissionRepository.findByWithdrawalId(w.getId())).thenReturn(List.of(c1, c2));

            WithdrawalDTO dto = service.rejectWithdrawal(w.getId(), "Account name does not match");

            assertThat(dto.status()).isEqualTo(Withdrawal.WithdrawalStatus.REJECTED);
            assertThat(w.getAdminNote()).isEqualTo("Account name does not match");
            assertThat(c1.getWithdrawal()).isNull();
            assertThat(c2.getWithdrawal()).isNull();
            assertThat(c1.getStatus()).isEqualTo(Commission.CommissionStatus.PROCESSED);
            verify(notifier).withdrawalRejected(w);
        }
    }

    @Nested
    class Refunds {
        @Test
        void unpaidCommissionIsCancelled() {
            Booking booking = booking(activity, seeker, 1, Booking.BookingStatus.COMPLETED);
            Commission c = commission(host, booking, "13500.00");
            when(commissionRepository.findByBookingId(booking.getId())).thenReturn(Optional.of(c));

            service.cancelBookingCommission(booking.getId(), "Host no-show");

            assertThat(c.getStatus()).isEqualTo(Commission.CommissionStatus.CANCELLED);
            verify(commissionRepository).save(c);
        }

        @Test
        void withdrawnCommissionIsPutOnHoldForAnAdmin() {
            Booking booking = booking(activity, seeker, 1, Booking.BookingStatus.COMPLETED);
            Commission c = commission(host, booking, "13500.00");
            c.setWithdrawal(new Withdrawal());
            when(commissionRepository.findByBookingId(booking.getId())).thenReturn(Optional.of(c));

            service.cancelBookingCommission(booking.getId(), "Host no-show");

            assertThat(c.getStatus()).isEqualTo(Commission.CommissionStatus.ON_HOLD);
        }

        @Test
        void bookingWithoutCommissionIsFine() {
            UUID bookingId = UUID.randomUUID();
            when(commissionRepository.findByBookingId(bookingId)).thenReturn(Optional.empty());

            service.cancelBookingCommission(bookingId, "Cancelled before the activity");

            verify(commissionRepository, never()).save(any());
        }
    }

    @Test
    void hostSummaryShowsBalancePlanAndRate() {
        when(commissionRepository.sumAvailableHostEarnings(host.getId())).thenReturn(new BigDecimal("10000"));
        when(commissionRepository.sumHostEarningsByStatus(host.getId(), Commission.CommissionStatus.PROCESSED)).thenReturn(new BigDecimal("25000"));
        when(commissionRepository.sumHostEarningsByStatus(host.getId(), Commission.CommissionStatus.PAID_OUT)).thenReturn(new BigDecimal("50000"));
        hostPlan(Subscription.PlanType.PREMIUM);

        Map<String, Object> summary = service.getHostCommissionSummary(host.getId());

        assertThat((BigDecimal) summary.get("availableBalance")).isEqualByComparingTo("10000");
        assertThat((BigDecimal) summary.get("pendingWithdrawal")).isEqualByComparingTo("15000");
        assertThat((BigDecimal) summary.get("totalEarnings")).isEqualByComparingTo("75000");
        assertThat(summary.get("plan")).isEqualTo("PREMIUM");
        assertThat((BigDecimal) summary.get("commissionRate")).isEqualByComparingTo("0.08");
    }
}
