package com.chainstore.mock.logistics.enums;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class TrackStateTest {

    @Test
    void autoSequenceRunsFromCollectedToSigned() {
        assertThat(TrackState.AUTO_SEQUENCE).extracting(TrackState::code).containsExactly("1", "0", "1001", "5", "301");
        assertThat(TrackState.COLLECTED.nextAuto()).contains(TrackState.IN_TRANSIT);
        assertThat(TrackState.DELIVERING.nextAuto()).contains(TrackState.SIGNED);
        assertThat(TrackState.SIGNED.nextAuto()).isEmpty();
        assertThat(TrackState.DIFFICULT.nextAuto()).isEmpty();
        assertThat(TrackState.RETURNING.nextAuto()).isEmpty();
    }

    @Test
    void advancedCodesMapToTheirBasicStates() {
        assertThat(TrackState.ARRIVED_CITY.basicCode()).isEqualTo("0");
        assertThat(TrackState.SIGNED.basicCode()).isEqualTo("3");
        // 拒签（14）属于退签（4）
        assertThat(TrackState.REJECTED.code()).isEqualTo("14");
        assertThat(TrackState.REJECTED.basicCode()).isEqualTo("4");
        assertThat(TrackState.REJECTED.basicName()).isEqualTo("退签");
    }

    @Test
    void onlySignedAndReturnSignedStatesAreTerminal() {
        assertThat(Arrays.stream(TrackState.values()).filter(TrackState::terminal))
                .containsExactly(TrackState.SIGNED, TrackState.RETURN_SIGNED, TrackState.REJECTED);
        assertThat(Arrays.stream(TrackState.values()).filter(TrackState::signed)).containsExactly(TrackState.SIGNED);
    }

    @Test
    void codesAreUniqueAndLookUpWorks() {
        assertThat(Arrays.stream(TrackState.values()).map(TrackState::code)).doesNotHaveDuplicates();
        assertThat(TrackState.ofCode("6")).contains(TrackState.RETURNING);
        assertThat(TrackState.ofCode("999")).isEmpty();
    }
}
