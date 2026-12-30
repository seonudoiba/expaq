package com.abiodun.expaq.service.impl;

import com.abiodun.expaq.model.Booking;
import com.abiodun.expaq.model.NotificationType;
import com.abiodun.expaq.model.User;
import com.abiodun.expaq.service.INotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static com.abiodun.expaq.support.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserNotifierTest {

    @Mock INotificationService notificationService;
    @InjectMocks UserNotifier notifier;

    @Test
    void confirmedBookingNotifiesSeekerAndHost() {
        User host = user("Ada");
        User seeker = user("Tunde");
        Booking booking = booking(activity(host, "15000.00", 10), seeker, 2, Booking.BookingStatus.CONFIRMED);

        notifier.bookingConfirmed(booking);

        verify(notificationService).createNotification(eq(seeker.getId()), eq("Booking confirmed"),
                contains("Lagos food walk"), eq(NotificationType.BOOKING_CONFIRMED), any());
        verify(notificationService).createNotification(eq(host.getId()), eq("New booking"),
                contains("2 guests"), eq(NotificationType.BOOKING_CREATED), any());
    }

    @Test
    void notificationFailureDoesNotBreakTheCaller() {
        User host = user("Ada");
        Booking booking = booking(activity(host, "15000.00", 10), user("Tunde"), 1, Booking.BookingStatus.CONFIRMED);
        when(notificationService.createNotification(any(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("websocket down"));

        assertThatCode(() -> notifier.bookingConfirmed(booking)).doesNotThrowAnyException();
        assertThatCode(() -> notifier.refundIssued(booking, new BigDecimal("15000"))).doesNotThrowAnyException();
    }

    @Test
    void amountsAreShownInNaira() {
        assertThat(UserNotifier.naira(new BigDecimal("27600"))).contains("27,600.00");
    }
}
