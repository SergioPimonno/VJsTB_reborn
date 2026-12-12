package com.vjstb.ledscheme.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;

class OpticalPortGroupsTest {
    @ParameterizedTest @CsvSource({"8,8,1,8", "16,9,9,16", "40,40,33,40", "10,10,1,10", "20,11,11,20"})
    void completeEthernetBlocksGiveEightPriority(int count, int port, int first, int last) {
        assertEquals(new OpticalPortGroups.Block(first, last), OpticalPortGroups.containing(count, port));
    }
    @ParameterizedTest @CsvSource({"0,1", "7,1", "12,1", "18,1", "16,0", "16,17", "-8,1"})
    void unknownAndOutOfRangeAreNotGuessed(int count, int port) {
        assertNull(OpticalPortGroups.containing(count, port));
    }
}
