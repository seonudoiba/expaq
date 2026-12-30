package com.abiodun.expaq.service.impl;

import com.abiodun.expaq.dto.PaymentDTO;
import com.abiodun.expaq.model.*;
import com.abiodun.expaq.model.Payment.PaymentStatus;
import com.abiodun.expaq.repository.BookingRepository;
import com.abiodun.expaq.repository.PaymentRepository;
import com.abiodun.expaq.repository.UserRepository;
import com.abiodun.expaq.service.CommissionService;
import com.abiodun.expaq.service.payment.PaymentProvider;
import com.abiodun.expaq.service.payment.PaystackPaymentProvider;
import com.abiodun.expaq.service.payment.StripePaymentProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static com.abiodun.expaq.support.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceImplTest {

    @Mock PaymentRepository paymentRepository;
    @Mock BookingRepository bookingRepository;
    @Mock UserRepository userRepository;
    @Mock StripePaymentProvider stripePaymentProvider;
    @Mock PaystackPaymentProvider paystackPaymentProvider;
    @Mock CommissionService commissionService;
    @Mock UserNotifier notifier;
    @InjectMocks PaymentServiceImpl service;

    User host;
    User seeker;
    Booking booking;

    @BeforeEach
    void setUp() {
        host = user("Ada");
        seeker = user("Tunde");
        booking = booking(activity(host, "15000.00", 10), seeker, 2, Booking.BookingStatus.PENDING);
    }

    private Payment pendingPaystackPayment() {
        Payment p = payment(booking, "PAYSTACK", PaymentStatus.PENDING);
        lenient().when(paymentRepository.findByPaymentProviderReference(p.getPaymentProviderReference())).thenReturn(p);
        lenient().when(paymentRepository.findById(p.getId())).thenReturn(Optional.of(p));
        lenient().when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        return p;
    }

    @Nested
    class CreatePayment {
        @Test
        void cannotPayForSomeoneElsesBooking() {
            when(bookingRepository.findById(booking.getId())).thenReturn(Optional.of(booking));

            assertThatThrownBy(() -> service.createPayment(booking.getId(), host.getId(), "PAYSTACK"))
                    .isInstanceOf(IllegalArgumentException.class);
            verifyNoInteractions(paystackPaymentProvider);
        }

        @Test
        void cannotPayForACancelledBooking() {
            booking.setStatus(Booking.BookingStatus.CANCELLED);
            when(bookingRepository.findById(booking.getId())).thenReturn(Optional.of(booking));

            assertThatThrownBy(() -> service.createPayment(booking.getId(), seeker.getId(), "PAYSTACK"))
                    .isInstanceOf(IllegalStateException.class);
            verifyNoInteractions(paystackPaymentProvider);
        }

        @Test
        void cannotPayTwice() {
            when(bookingRepository.findById(booking.getId())).thenReturn(Optional.of(booking));
            when(paymentRepository.findByBookingIdAndStatus(booking.getId(), PaymentStatus.COMPLETED))
                    .thenReturn(payment(booking, "PAYSTACK", PaymentStatus.COMPLETED));

            assertThatThrownBy(() -> service.createPayment(booking.getId(), seeker.getId(), "PAYSTACK"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("already been paid");
            verifyNoInteractions(paystackPaymentProvider);
        }
    }

    @Nested
    class Confirm {
        @Test
        void verifiedPaymentCompletesAndConfirmsTheBooking() throws Exception {
            Payment p = pendingPaystackPayment();

            PaymentDTO dto = service.confirmPaymentByReference(p.getPaymentProviderReference(), "trx_1");

            verify(paystackPaymentProvider).confirmPayment(p.getPaymentProviderReference());
            assertThat(p.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
            assertThat(p.getTransactionId()).isEqualTo("trx_1");
            assertThat(booking.getStatus()).isEqualTo(Booking.BookingStatus.CONFIRMED);
            assertThat(booking.getPaymentDate()).isNotNull();
            verify(bookingRepository).save(booking);
            verify(notifier).bookingConfirmed(booking);
            assertThat(dto).isNotNull();
        }

        @Test
        void secondConfirmationIsANoOp() throws Exception {
            Payment p = pendingPaystackPayment();
            p.setStatus(PaymentStatus.COMPLETED);

            service.confirmPaymentByReference(p.getPaymentProviderReference(), "trx_1");

            verify(paystackPaymentProvider, never()).confirmPayment(anyString());
            verify(bookingRepository, never()).save(any());
        }

        @Test
        void paymentTheProviderDoesNotConfirmStaysPending() throws Exception {
            Payment p = pendingPaystackPayment();
            doThrow(new PaymentProvider.PaymentException("not successful"))
                    .when(paystackPaymentProvider).confirmPayment(p.getPaymentProviderReference());

            assertThatThrownBy(() -> service.confirmPaymentByReference(p.getPaymentProviderReference(), "trx_1"))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(p.getStatus()).isEqualTo(PaymentStatus.PENDING);
            assertThat(booking.getStatus()).isEqualTo(Booking.BookingStatus.PENDING);
            verify(paymentRepository, never()).save(any());
        }

        @Test
        void cancelledBookingIsNotReconfirmedByALatePayment() throws Exception {
            Payment p = pendingPaystackPayment();
            booking.setStatus(Booking.BookingStatus.CANCELLED);

            service.confirmPaymentByReference(p.getPaymentProviderReference(), "trx_1");

            assertThat(p.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
            assertThat(booking.getStatus()).isEqualTo(Booking.BookingStatus.CANCELLED);
            verifyNoInteractions(notifier);
        }

        @Test
        void unknownReferenceIsRejected() {
            assertThatThrownBy(() -> service.confirmPaymentByReference("nope", "trx"))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void stripePaymentsAreVerifiedWithStripe() throws Exception {
            Payment p = payment(booking, "STRIPE", PaymentStatus.PENDING);
            when(paymentRepository.findById(p.getId())).thenReturn(Optional.of(p));
            when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            service.updatePaymentStatus(p.getId(), PaymentStatus.COMPLETED, "pi_1");

            verify(stripePaymentProvider).confirmPayment(p.getPaymentProviderReference());
            verifyNoInteractions(paystackPaymentProvider);
        }
    }

    @Nested
    class Fail {
        @Test
        void pendingPaymentIsMarkedFailed() {
            Payment p = pendingPaystackPayment();

            service.failPaymentByReference(p.getPaymentProviderReference(), "Declined");

            assertThat(p.getStatus()).isEqualTo(PaymentStatus.FAILED);
            assertThat(p.getErrorMessage()).isEqualTo("Declined");
        }

        @Test
        void completedPaymentIsNotOverwrittenByAFailureEvent() {
            Payment p = pendingPaystackPayment();
            p.setStatus(PaymentStatus.COMPLETED);

            service.failPaymentByReference(p.getPaymentProviderReference(), "Declined");

            assertThat(p.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
            verify(paymentRepository, never()).save(any());
        }

        @Test
        void statusEndpointCannotMarkARefundWithoutRefunding() {
            Payment p = pendingPaystackPayment();
            p.setStatus(PaymentStatus.COMPLETED);

            assertThatThrownBy(() -> service.updatePaymentStatus(p.getId(), PaymentStatus.REFUNDED, null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(p.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        }
    }

    @Nested
    class Refund {
        @Test
        void refundReturnsTheMoneyAndCancelsCommission() throws Exception {
            Payment p = pendingPaystackPayment();
            p.setStatus(PaymentStatus.COMPLETED);
            booking.setStatus(Booking.BookingStatus.CONFIRMED);

            service.processRefund(p.getId(), "Host cancelled");

            verify(paystackPaymentProvider).refundPayment(p.getPaymentProviderReference(), new BigDecimal("30000.00"));
            assertThat(p.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
            assertThat(booking.getStatus()).isEqualTo(Booking.BookingStatus.REFUNDED);
            assertThat(booking.getCancellationReason()).isEqualTo("Host cancelled");
            assertThat(booking.getActivity()).as("booking keeps its activity").isNotNull();
            verify(commissionService).cancelBookingCommission(booking.getId(), "Host cancelled");
            verify(notifier).refundIssued(booking, new BigDecimal("30000.00"));
        }

        @Test
        void onlyCompletedPaymentsCanBeRefunded() throws Exception {
            Payment p = pendingPaystackPayment();

            assertThatThrownBy(() -> service.processRefund(p.getId(), "reason"))
                    .isInstanceOf(IllegalStateException.class);
            verify(paystackPaymentProvider, never()).refundPayment(anyString(), any());
        }

        @Test
        void aPaymentCannotBeRefundedTwice() throws Exception {
            Payment p = pendingPaystackPayment();
            p.setStatus(PaymentStatus.REFUNDED);

            assertThatThrownBy(() -> service.processRefund(p.getId(), "reason"))
                    .isInstanceOf(IllegalStateException.class);
            verify(paystackPaymentProvider, never()).refundPayment(anyString(), any());
        }

        @Test
        void failedProviderRefundChangesNothing() throws Exception {
            Payment p = pendingPaystackPayment();
            p.setStatus(PaymentStatus.COMPLETED);
            booking.setStatus(Booking.BookingStatus.CONFIRMED);
            doThrow(new PaymentProvider.PaymentException("Paystack down"))
                    .when(paystackPaymentProvider).refundPayment(anyString(), any());

            assertThatThrownBy(() -> service.processRefund(p.getId(), "reason"))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(p.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
            assertThat(booking.getStatus()).isEqualTo(Booking.BookingStatus.CONFIRMED);
            verifyNoInteractions(commissionService);
        }
    }
}
