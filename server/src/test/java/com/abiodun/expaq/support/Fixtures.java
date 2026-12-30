package com.abiodun.expaq.support;

import com.abiodun.expaq.model.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Small builders for entities used in unit tests. */
public final class Fixtures {

    private Fixtures() {}

    public static User user(String first) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setFirstName(first);
        u.setLastName("Test");
        u.setEmail(first.toLowerCase() + "@example.com");
        return u;
    }

    public static Activity activity(User host, String price, Integer maxParticipants) {
        Activity a = new Activity();
        a.setId(UUID.randomUUID());
        a.setTitle("Lagos food walk");
        a.setHost(host);
        a.setPrice(new BigDecimal(price));
        a.setMaxParticipants(maxParticipants);
        return a;
    }

    public static Booking booking(Activity activity, User seeker, int guests, Booking.BookingStatus status) {
        Booking b = new Booking();
        b.setId(UUID.randomUUID());
        b.setActivity(activity);
        b.setUser(seeker);
        b.setHost(activity.getHost());
        b.setNumberOfGuests(guests);
        b.setStatus(status);
        b.setStartTime(LocalDateTime.now().minusHours(3));
        b.setEndTime(LocalDateTime.now().minusHours(1));
        b.calculateTotalPrice();
        return b;
    }

    public static Subscription subscription(User host, Subscription.PlanType plan) {
        Subscription s = new Subscription();
        s.setId(UUID.randomUUID());
        s.setUser(host);
        s.setPlanType(plan);
        s.setStatus(Subscription.SubscriptionStatus.ACTIVE);
        return s;
    }

    public static Commission commission(User host, Booking booking, String hostEarnings) {
        Commission c = new Commission();
        c.setId(UUID.randomUUID());
        c.setHost(host);
        c.setBooking(booking);
        c.setActivity(booking.getActivity());
        c.setBookingAmount(booking.getTotalPrice());
        c.setCommissionRate(new BigDecimal("0.10"));
        c.setHostEarnings(new BigDecimal(hostEarnings));
        c.setCommissionAmount(booking.getTotalPrice().subtract(new BigDecimal(hostEarnings)));
        c.setStatus(Commission.CommissionStatus.PROCESSED);
        return c;
    }

    public static Payment payment(Booking booking, String provider, Payment.PaymentStatus status) {
        Payment p = new Payment();
        p.setId(UUID.randomUUID());
        p.setBooking(booking);
        p.setUser(booking.getUser());
        p.setAmount(booking.getTotalPrice());
        p.setPaymentProvider(provider);
        p.setPaymentMethod(Payment.PaymentMethod.valueOf(provider));
        p.setPaymentProviderReference("ref_" + UUID.randomUUID().toString().substring(0, 8));
        p.setStatus(status);
        return p;
    }
}
