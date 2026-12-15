package com.chainstore.fulfillment.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class TrackStatesTest {

    @Test
    void basicStatesMapToThemselves() {
        for (String state : List.of("0", "1", "2", "3", "4", "5", "6", "7", "8", "10", "11", "12", "13")) {
            assertThat(TrackStates.basicOf(state)).isEqualTo(state);
        }
    }

    @Test
    void advancedStatesMapToTheirBasicState() {
        assertThat(List.of("101", "102", "103")).allSatisfy(s -> assertThat(TrackStates.basicOf(s)).isEqualTo(TrackStates.COLLECTED));
        assertThat(List.of("1001", "1002", "1003")).allSatisfy(s -> assertThat(TrackStates.basicOf(s)).isEqualTo(TrackStates.IN_TRANSIT));
        assertThat(TrackStates.basicOf("501")).isEqualTo(TrackStates.DELIVERING);
        assertThat(List.of("301", "302", "303", "304")).allSatisfy(s -> assertThat(TrackStates.basicOf(s)).isEqualTo(TrackStates.SIGNED));
        assertThat(List.of("201", "205", "210")).allSatisfy(s -> assertThat(TrackStates.basicOf(s)).isEqualTo(TrackStates.DIFFICULT));
        // 拒签（14）和已销单（401）属于退签
        assertThat(TrackStates.basicOf("14")).isEqualTo(TrackStates.RETURN_SIGNED);
        assertThat(TrackStates.basicOf("401")).isEqualTo(TrackStates.RETURN_SIGNED);
    }

    @Test
    void unknownBlankAndNullAreLeftAlone() {
        assertThat(TrackStates.basicOf(null)).isNull();
        assertThat(TrackStates.basicOf(" 301 ")).isEqualTo("3");
        assertThat(TrackStates.basicOf("999")).isEqualTo("999");
        assertThat(TrackStates.basicOf("")).isEmpty();
    }

    @Test
    void resultExposesItsBasicState() {
        assertThat(new TrackResult("yuantong", "YT1", "14", false, null).basicState()).isEqualTo("4");
        assertThat(new TrackResult("yuantong", "YT1", "14", false, null).nodes()).isEmpty();
        assertThat(new TrackResult("yuantong", "YT1", null, false, List.of()).basicState()).isNull();
    }

    @Test
    void monitorStatusParsesKnownValuesCaseInsensitively() {
        assertThat(TrackMonitorStatus.of("polling")).isEqualTo(TrackMonitorStatus.POLLING);
        assertThat(TrackMonitorStatus.of("SHUTDOWN")).isEqualTo(TrackMonitorStatus.SHUTDOWN);
        assertThat(TrackMonitorStatus.of(" abort ")).isEqualTo(TrackMonitorStatus.ABORT);
        assertThat(TrackMonitorStatus.of("updateall")).isEqualTo(TrackMonitorStatus.UPDATEALL);
        assertThat(TrackMonitorStatus.of("something")).isEqualTo(TrackMonitorStatus.UNKNOWN);
        assertThat(TrackMonitorStatus.of(null)).isEqualTo(TrackMonitorStatus.UNKNOWN);
    }

    @Test
    void subscriptionRequiresCompanyAndWaybillAndNormalizesPhone() {
        TrackSubscription subscription = new TrackSubscription(" shunfeng ", " SF1 ", "  ");
        assertThat(subscription.providerCompanyCode()).isEqualTo("shunfeng");
        assertThat(subscription.waybillNo()).isEqualTo("SF1");
        assertThat(subscription.phone()).isNull();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new TrackSubscription("", "SF1", null))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new TrackSubscription("shunfeng", null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
