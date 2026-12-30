package com.abiodun.expaq.service.impl;

import com.abiodun.expaq.model.Activity;
import com.abiodun.expaq.model.Booking;
import com.abiodun.expaq.model.User;
import com.abiodun.expaq.repository.BookingRepository;
import com.abiodun.expaq.service.CommissionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static com.abiodun.expaq.support.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingCompletionJobTest {

    @Mock BookingRepository bookingRepository;
    @Mock CommissionService commissionService;
    @InjectMocks BookingCompletionJob job;

    final User host = user("Ada");
    final Activity activity = activity(host, "15000.00", 10);

    @Test
    void endedConfirmedBookingsAreCompleted() {
        Booking b1 = booking(activity, user("Tunde"), 1, Booking.BookingStatus.CONFIRMED);
        Booking b2 = booking(activity, user("Kemi"), 2, Booking.BookingStatus.CONFIRMED);
        LocalDateTime now = LocalDateTime.now();
        when(bookingRepository.findByStatusAndEndTimeBefore(Booking.BookingStatus.CONFIRMED, now)).thenReturn(List.of(b1, b2));

        int completed = job.completeEndedBookings(now);

        assertThat(completed).isEqualTo(2);
        assertThat(b1.getStatus()).isEqualTo(Booking.BookingStatus.COMPLETED);
        assertThat(b2.getStatus()).isEqualTo(Booking.BookingStatus.COMPLETED);
        verify(bookingRepository).saveAll(List.of(b1, b2));
    }

    @Test
    void oneFailingCommissionDoesNotStopTheOthers() {
        Booking b1 = booking(activity, user("Tunde"), 1, Booking.BookingStatus.COMPLETED);
        Booking b2 = booking(activity, user("Kemi"), 2, Booking.BookingStatus.COMPLETED);
        when(bookingRepository.findCompletedWithoutCommission()).thenReturn(List.of(b1, b2));
        when(commissionService.processBookingCommission(b1.getId())).thenThrow(new IllegalStateException("boom"));

        int created = job.createMissingCommissions();

        assertThat(created).isEqualTo(1);
        verify(commissionService).processBookingCommission(b2.getId());
    }

    @Test
    void runCompletesThenCreatesCommissions() {
        Booking b = booking(activity, user("Tunde"), 1, Booking.BookingStatus.CONFIRMED);
        when(bookingRepository.findByStatusAndEndTimeBefore(eq(Booking.BookingStatus.CONFIRMED), any())).thenReturn(List.of(b));
        when(bookingRepository.findCompletedWithoutCommission()).thenReturn(List.of(b));

        job.run();

        var order = inOrder(bookingRepository, commissionService);
        order.verify(bookingRepository).saveAll(List.of(b));
        order.verify(commissionService).processBookingCommission(b.getId());
    }
}
