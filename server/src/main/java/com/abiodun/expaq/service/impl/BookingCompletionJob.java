package com.abiodun.expaq.service.impl;

import com.abiodun.expaq.model.Booking;
import com.abiodun.expaq.repository.BookingRepository;
import com.abiodun.expaq.service.CommissionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Marks confirmed bookings COMPLETED once their end time has passed, then creates
 * their commission so the host's earnings become available to withdraw.
 *
 * The second pass also picks up any completed booking whose commission failed earlier,
 * so a failure in one run is retried in the next.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BookingCompletionJob {

    private final BookingRepository bookingRepository;
    private final CommissionService commissionService;

    @Scheduled(cron = "0 */15 * * * *") // every 15 minutes
    public void run() {
        int completed = completeEndedBookings(LocalDateTime.now());
        int commissioned = createMissingCommissions();
        if (completed > 0 || commissioned > 0) {
            log.info("Booking completion: {} bookings completed, {} commissions created", completed, commissioned);
        }
    }

    int completeEndedBookings(LocalDateTime now) {
        List<Booking> ended = bookingRepository.findByStatusAndEndTimeBefore(Booking.BookingStatus.CONFIRMED, now);
        for (Booking booking : ended) {
            booking.setStatus(Booking.BookingStatus.COMPLETED);
            booking.setUpdatedAt(now);
        }
        bookingRepository.saveAll(ended);
        return ended.size();
    }

    int createMissingCommissions() {
        int created = 0;
        for (Booking booking : bookingRepository.findCompletedWithoutCommission()) {
            try {
                commissionService.processBookingCommission(booking.getId());
                created++;
            } catch (RuntimeException e) {
                log.error("Could not create commission for booking {}: {}", booking.getId(), e.getMessage());
            }
        }
        return created;
    }
}
