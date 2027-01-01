package com.abiodun.expaq.model;

import org.junit.jupiter.api.Test;

import static com.abiodun.expaq.support.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActivityCapacityTest {

    final User host = user("Ada");

    @Test
    void capacityCountsGuestsNotBookings() {
        Activity activity = activity(host, "5000.00", 5);
        activity.addBooking(booking(activity, user("Tunde"), 4, Booking.BookingStatus.PENDING));

        assertThat(activity.getBookedGuests()).isEqualTo(4);
        assertThat(activity.canAccommodateBooking(1)).isTrue();
        assertThat(activity.canAccommodateBooking(2)).isFalse();
    }

    @Test
    void cancelledAndRefundedBookingsFreeTheirPlaces() {
        Activity activity = activity(host, "5000.00", 5);
        Booking cancelled = booking(activity, user("Tunde"), 3, Booking.BookingStatus.PENDING);
        Booking refunded = booking(activity, user("Kemi"), 2, Booking.BookingStatus.CONFIRMED);
        activity.addBooking(cancelled);
        activity.addBooking(refunded);
        assertThat(activity.canAccommodateBooking(1)).isFalse();

        cancelled.cancel("Change of plans");
        refunded.setStatus(Booking.BookingStatus.REFUNDED);

        assertThat(activity.getBookedGuests()).isZero();
        assertThat(activity.canAccommodateBooking(5)).isTrue();
        assertThat(cancelled.getActivity()).isSameAs(activity);
    }

    @Test
    void overbookingIsRejected() {
        Activity activity = activity(host, "5000.00", 2);
        Booking tooBig = booking(activity, user("Tunde"), 3, Booking.BookingStatus.PENDING);

        assertThatThrownBy(() -> activity.addBooking(tooBig)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void zeroGuestsIsNotABooking() {
        assertThat(activity(host, "5000.00", 5).canAccommodateBooking(0)).isFalse();
    }

    @Test
    void noLimitWhenMaxParticipantsIsNotSet() {
        assertThat(activity(host, "5000.00", null).canAccommodateBooking(50)).isTrue();
    }
}
