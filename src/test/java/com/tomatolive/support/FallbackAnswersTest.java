package com.tomatolive.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.support.application.FallbackAnswers;
import org.junit.jupiter.api.Test;

class FallbackAnswersTest {

    @Test
    void detectsContradictions() {
        assertThat(FallbackAnswers.contradicts("Your order has been delivered!", "READY")).isTrue();
        assertThat(FallbackAnswers.contradicts("It will be delivered in 10 minutes", "PICKED_UP")).isFalse();
        assertThat(FallbackAnswers.contradicts("Your order was cancelled", "PLACED")).isTrue();
        assertThat(FallbackAnswers.contradicts("Your order has been delivered", "DELIVERED")).isFalse();
    }

    @Test
    void detectsWhetherTheRealStatusIsMentioned() {
        assertThat(FallbackAnswers.mentionsStatus("It is ready at the restaurant", "READY")).isTrue();
        assertThat(FallbackAnswers.mentionsStatus("Your rider is on the way", "PICKED_UP")).isTrue();
        assertThat(FallbackAnswers.mentionsStatus("We are on it", "READY")).isFalse();
    }
}
