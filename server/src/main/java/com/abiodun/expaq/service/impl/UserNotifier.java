package com.abiodun.expaq.service.impl;

import com.abiodun.expaq.model.Booking;
import com.abiodun.expaq.model.Commission;
import com.abiodun.expaq.model.NotificationType;
import com.abiodun.expaq.model.Withdrawal;
import com.abiodun.expaq.service.INotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * In-app notifications for booking and money events. Sending is best effort:
 * a failure is logged and never interrupts the payment or payout that triggered it.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserNotifier {

    private final INotificationService notificationService;

    public void bookingConfirmed(Booking booking) {
        String title = activityTitle(booking);
        send(booking.getUser() != null ? booking.getUser().getId() : null,
                "Booking confirmed",
                "Your booking for " + title + " is confirmed. Payment received: " + naira(booking.getTotalPrice()) + ".",
                NotificationType.BOOKING_CONFIRMED,
                Map.of("bookingId", String.valueOf(booking.getId()), "link", "/bookings/" + booking.getId()));
        UUID hostId = booking.getActivity() != null && booking.getActivity().getHost() != null
                ? booking.getActivity().getHost().getId() : null;
        send(hostId,
                "New booking",
                booking.getNumberOfGuests() + " guest" + (booking.getNumberOfGuests() == 1 ? "" : "s")
                        + " booked " + title + " and paid " + naira(booking.getTotalPrice()) + ".",
                NotificationType.BOOKING_CREATED,
                Map.of("bookingId", String.valueOf(booking.getId()), "link", "/host/dashboard"));
    }

    public void refundIssued(Booking booking, BigDecimal amount) {
        send(booking.getUser() != null ? booking.getUser().getId() : null,
                "Refund issued",
                naira(amount) + " for " + activityTitle(booking) + " is on its way back to you.",
                NotificationType.BOOKING_CANCELLED,
                Map.of("bookingId", String.valueOf(booking.getId()), "link", "/bookings/" + booking.getId()));
    }

    public void earningsAvailable(Commission commission) {
        send(commission.getHost() != null ? commission.getHost().getId() : null,
                "Earnings available",
                naira(commission.getHostEarnings()) + " from " + activityTitle(commission.getBooking()) + " is ready to withdraw.",
                NotificationType.SUCCESS,
                Map.of("commissionId", String.valueOf(commission.getId()), "link", "/host/earnings"));
    }

    public void withdrawalPaid(Withdrawal withdrawal) {
        send(withdrawal.getHost() != null ? withdrawal.getHost().getId() : null,
                "Payout sent",
                naira(withdrawal.getAmount()) + " has been sent to your bank account. Reference: " + withdrawal.getPaymentReference() + ".",
                NotificationType.SUCCESS,
                Map.of("withdrawalId", String.valueOf(withdrawal.getId()), "link", "/host/earnings"));
    }

    public void withdrawalRejected(Withdrawal withdrawal) {
        send(withdrawal.getHost() != null ? withdrawal.getHost().getId() : null,
                "Withdrawal not paid",
                "Your withdrawal of " + naira(withdrawal.getAmount()) + " was not paid: " + withdrawal.getAdminNote()
                        + ". The money is available to withdraw again.",
                NotificationType.WARNING,
                Map.of("withdrawalId", String.valueOf(withdrawal.getId()), "link", "/host/earnings"));
    }

    private void send(UUID userId, String title, String message, NotificationType type, Map<String, String> data) {
        if (userId == null) {
            return;
        }
        try {
            notificationService.createNotification(userId, title, message, type, data);
        } catch (RuntimeException e) {
            log.warn("Could not send '{}' notification to {}: {}", title, userId, e.getMessage());
        }
    }

    private static String activityTitle(Booking booking) {
        return booking != null && booking.getActivity() != null && booking.getActivity().getTitle() != null
                ? booking.getActivity().getTitle() : "your activity";
    }

    static String naira(BigDecimal amount) {
        NumberFormat format = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("en-NG"));
        return format.format(amount != null ? amount : BigDecimal.ZERO);
    }
}
