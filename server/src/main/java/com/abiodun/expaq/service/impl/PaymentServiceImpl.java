package com.abiodun.expaq.service.impl;

import com.abiodun.expaq.dto.PaymentDTO;
import com.abiodun.expaq.exception.ResourceNotFoundException;
import com.abiodun.expaq.model.Booking;
import com.abiodun.expaq.model.Payment;
import com.abiodun.expaq.model.Payment.PaymentMethod;
import com.abiodun.expaq.model.Payment.PaymentStatus;
import com.abiodun.expaq.model.User;
import com.abiodun.expaq.repository.BookingRepository;
import com.abiodun.expaq.repository.PaymentRepository;
import com.abiodun.expaq.repository.UserRepository;
import com.abiodun.expaq.service.CommissionService;
import com.abiodun.expaq.service.IPaymentService;
import com.abiodun.expaq.service.payment.PaymentProvider;
import com.abiodun.expaq.service.payment.PaystackClient;
import com.abiodun.expaq.service.payment.StripePaymentProvider;
import com.abiodun.expaq.service.payment.PaystackPaymentProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentServiceImpl implements IPaymentService {

    private final PaymentRepository paymentRepository;
    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final StripePaymentProvider stripePaymentProvider;
    private final PaystackPaymentProvider paystackPaymentProvider;
    private final CommissionService commissionService;
    private final UserNotifier notifier;

    private boolean isValidEmail(String email) {
        if (email == null || email.trim().isEmpty()) {
            return false;
        }
        // Basic email format validation
        String emailRegex = "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+$";
        return email.matches(emailRegex);
    }

    @Override
    @Transactional
    public PaymentDTO createPayment(UUID bookingId, UUID userId, String paymentMethod) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));

        if (booking.getUser() == null || !booking.getUser().getId().equals(userId)) {
            throw new IllegalArgumentException("You can only pay for your own booking");
        }
        if (booking.getStatus() != Booking.BookingStatus.PENDING) {
            throw new IllegalStateException("This booking is " + booking.getStatus().name().toLowerCase() + " and cannot be paid for");
        }
        if (paymentRepository.findByBookingIdAndStatus(bookingId, PaymentStatus.COMPLETED) != null) {
            throw new IllegalStateException("This booking has already been paid for");
        }

        // Use the new query to ensure email is properly loaded
        User user = userRepository.findByIdForPayment(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        log.info("Creating payment for user: {}, email: {}", user.getId(), user.getEmail());

        // Validate user email for Paystack payments
        if (paymentMethod.equalsIgnoreCase("PAYSTACK")) {
            if (!isValidEmail(user.getEmail())) {
                log.error("Invalid email format for user: {}, email: {}", user.getId(), user.getEmail());
                throw new IllegalArgumentException("A valid email address is required for Paystack payments");
            }
            log.info("Using email: {} for Paystack payment", user.getEmail());
        }

        Payment payment = new Payment();
        payment.setBooking(booking);
        payment.setUser(user);
        payment.setAmount(booking.getTotalPrice());
        payment.setPaymentMethod(PaymentMethod.valueOf(paymentMethod.toUpperCase()));
        payment.setStatus(PaymentStatus.PENDING);  // Set initial status to PENDING

        // Set currency based on payment provider
        if (paymentMethod.equalsIgnoreCase("PAYSTACK")) {
            payment.setCurrency(Payment.Currency.NGN);
        } else {
            payment.setCurrency(Payment.Currency.USD);
        }

        try {
            PaystackClient.PaymentInitResponse paystackResponse = null;
            if (paymentMethod.equalsIgnoreCase("STRIPE")) {
                payment.setPaymentProvider("STRIPE");
                String stripePaymentIntentId = stripePaymentProvider.createPaymentIntent(payment);
                payment.setPaymentProviderReference(stripePaymentIntentId);
            } else if (paymentMethod.equalsIgnoreCase("PAYSTACK")) {
                payment.setPaymentProvider("PAYSTACK");
                paystackResponse = paystackPaymentProvider.createPaymentIntent(payment);
                payment.setPaymentProviderReference(paystackResponse.getReference());
            } else {
                throw new IllegalArgumentException("Unsupported payment method: " + paymentMethod);
            }

            Payment savedPayment = paymentRepository.save(payment);
            PaymentDTO paymentDTO = PaymentDTO.fromPayment(savedPayment);

            // Set the authorization URL if it's a Paystack payment
            if (paystackResponse != null) {
                paymentDTO.setAuthorizationUrl(paystackResponse.getAuthorizationUrl());
                paymentDTO.setAccess_code(paystackResponse.getAccessCode());
            }

            log.info("Created payment for booking {} by user {} with provider {}",
                    bookingId, userId, paymentMethod);
            
            return paymentDTO;
        } catch (PaymentProvider.PaymentException e) {
            log.error("Error creating payment", e);
            payment.setStatus(PaymentStatus.FAILED);
            payment.setErrorMessage(e.getMessage());
            paymentRepository.save(payment);
            throw new RuntimeException("Failed to create payment: " + e.getMessage());
        }
    }

    @Override
    public PaymentDTO getPayment(UUID paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        return PaymentDTO.fromPayment(payment);
    }

    @Override
    public List<PaymentDTO> getUserPayments(UUID userId) {
        return paymentRepository.findByUserId(userId).stream()
                .map(PaymentDTO::fromPayment)
                .collect(Collectors.toList());
    }

    @Override
    public List<PaymentDTO> getBookingPayments(UUID bookingId) {
        return paymentRepository.findByBookingId(bookingId).stream()
                .map(PaymentDTO::fromPayment)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public PaymentDTO updatePaymentStatus(UUID paymentId, PaymentStatus status, String transactionId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        return applyStatus(payment, status, transactionId);
    }

    @Override
    @Transactional
    public PaymentDTO confirmPaymentByReference(String providerReference, String transactionId) {
        return applyStatus(findByReference(providerReference), PaymentStatus.COMPLETED, transactionId);
    }

    @Override
    @Transactional
    public void failPaymentByReference(String providerReference, String reason) {
        Payment payment = findByReference(providerReference);
        if (payment.getStatus() != PaymentStatus.PENDING) {
            log.info("Ignoring failure for payment {}: already {}", payment.getId(), payment.getStatus());
            return;
        }
        payment.setStatus(PaymentStatus.FAILED);
        payment.setErrorMessage(reason);
        paymentRepository.save(payment);
    }

    private Payment findByReference(String providerReference) {
        Payment payment = providerReference != null ? paymentRepository.findByPaymentProviderReference(providerReference) : null;
        if (payment == null) {
            throw new IllegalArgumentException("No payment with reference " + providerReference);
        }
        return payment;
    }

    /**
     * Status rules:
     * - COMPLETED is set only after the provider confirms the charge succeeded; repeating it is a no-op.
     *   The booking is confirmed only if it is still waiting for payment.
     * - FAILED and CANCELLED apply only to a payment that is still PENDING.
     * - REFUNDED is set only by processRefund, which also refunds the money.
     */
    private PaymentDTO applyStatus(Payment payment, PaymentStatus status, String transactionId) {
        if (status == PaymentStatus.REFUNDED) {
            throw new IllegalArgumentException("Use the refund endpoint to refund a payment");
        }
        if (status == PaymentStatus.COMPLETED) {
            if (payment.getStatus() == PaymentStatus.COMPLETED) {
                return PaymentDTO.fromPayment(payment); // webhook and redirect both report the same payment
            }
            if (payment.getStatus() != PaymentStatus.PENDING && payment.getStatus() != PaymentStatus.FAILED) {
                throw new IllegalStateException("Payment is " + payment.getStatus() + " and cannot be completed");
            }
            try {
                provider(payment).confirmPayment(payment.getPaymentProviderReference());
            } catch (PaymentProvider.PaymentException e) {
                log.error("Provider did not confirm payment {}: {}", payment.getId(), e.getMessage());
                throw new IllegalStateException("Payment could not be verified with " + payment.getPaymentProvider());
            }

            Booking booking = payment.getBooking();
            if (booking.getStatus() == Booking.BookingStatus.PENDING || booking.getStatus() == Booking.BookingStatus.PAID) {
                booking.setPaymentId(payment.getId().toString());
                booking.setPaymentStatus("SUCCESS");
                booking.setPaymentDate(LocalDateTime.now());
                booking.confirm();
                bookingRepository.save(booking);
                notifier.bookingConfirmed(booking);
            } else {
                // e.g. the seeker cancelled before paying finished: the money needs to go back
                log.warn("Payment {} completed for booking {} in status {}; it needs a refund",
                        payment.getId(), booking.getId(), booking.getStatus());
            }
        } else if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new IllegalStateException("Payment is " + payment.getStatus() + " and cannot be changed to " + status);
        }

        payment.setStatus(status);
        payment.setTransactionId(transactionId);
        Payment updated = paymentRepository.save(payment);
        log.info("Payment {} is now {}", payment.getId(), status);
        return PaymentDTO.fromPayment(updated);
    }

    private PaymentProvider provider(Payment payment) {
        if ("STRIPE".equals(payment.getPaymentProvider())) {
            return stripePaymentProvider;
        }
        if ("PAYSTACK".equals(payment.getPaymentProvider())) {
            return paystackPaymentProvider;
        }
        throw new IllegalStateException("Unknown payment provider: " + payment.getPaymentProvider());
    }

    @Override
    @Transactional
    public PaymentDTO processRefund(UUID paymentId, String reason) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        if (payment.getStatus() != PaymentStatus.COMPLETED) {
            throw new IllegalStateException("Only a completed payment can be refunded; this one is " + payment.getStatus());
        }

        try {
            provider(payment).refundPayment(payment.getPaymentProviderReference(), payment.getAmount());
        } catch (PaymentProvider.PaymentException e) {
            log.error("Error processing refund", e);
            throw new IllegalStateException("Refund failed: " + e.getMessage());
        }

        payment.setStatus(PaymentStatus.REFUNDED);
        payment.setErrorMessage(reason);
        Payment updatedPayment = paymentRepository.save(payment);

        // REFUNDED no longer holds places on the activity
        Booking booking = payment.getBooking();
        booking.setStatus(Booking.BookingStatus.REFUNDED);
        booking.setCancellationReason(reason);
        bookingRepository.save(booking);
        commissionService.cancelBookingCommission(booking.getId(), reason);
        notifier.refundIssued(booking, payment.getAmount());

        log.info("Refunded payment {} for booking {}", paymentId, booking.getId());
        return PaymentDTO.fromPayment(updatedPayment);
    }

    @Override
    public List<PaymentDTO> getPaymentsByDateRange(UUID userId, LocalDateTime startDate, LocalDateTime endDate) {
        return paymentRepository.findByUserIdAndDateRange(userId, startDate, endDate).stream()
                .map(PaymentDTO::fromPayment)
                .collect(Collectors.toList());
    }

    @Override
    public Page<PaymentDTO> getUserPaymentsPaginated(UUID userId, Pageable pageable) {
        return paymentRepository.findByUserId(userId, pageable)
                .map(PaymentDTO::fromPayment);
    }

    @Override
    public BigDecimal getTotalAmountByUserAndStatus(UUID userId, PaymentStatus status) {
        return paymentRepository.getTotalAmountByUserIdAndStatus(userId, status);
    }

    @Override
    @Transactional
    public void cancelPayment(UUID paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));

        payment.setStatus(PaymentStatus.CANCELLED);
        paymentRepository.save(payment);
        log.info("Cancelled payment {}", paymentId);
    }

    @Override
    public PaymentDTO getPaymentByBookingAndStatus(UUID bookingId, PaymentStatus status) {
        Payment payment = paymentRepository.findByBookingIdAndStatus(bookingId, status);
        if (payment == null) {
            throw new ResourceNotFoundException("Payment not found for booking " + bookingId + " with status " + status);
        }
        return PaymentDTO.fromPayment(payment);
    }
}
