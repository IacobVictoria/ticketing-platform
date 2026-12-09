package ro.ticketing.booking;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

/** @EnableScheduling turns on @Scheduled methods (the job that expires unpaid reservations). */
@SpringBootApplication
@EnableScheduling
public class BookingApplication {

    public static void main(String[] args) {
        SpringApplication.run(BookingApplication.class, args);
    }

    /** "What time is it?" goes through this bean, so tests could use a fixed clock. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

}
