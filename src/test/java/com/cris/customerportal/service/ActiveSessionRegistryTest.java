package com.cris.customerportal.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActiveSessionRegistryTest {

    @Test
    void secondLoginSupersedesOnlyTheEarlierSessionOfThatUser() {
        ActiveSessionRegistry registry = new ActiveSessionRegistry();
        MockHttpSession laptop = new MockHttpSession();
        MockHttpSession tablet = new MockHttpSession();
        MockHttpSession otherUser = new MockHttpSession();

        registry.register("SREEJU", laptop);
        registry.register("OTHER", otherUser);
        assertFalse(registry.isSuperseded(laptop));

        registry.register("sreeju", tablet);

        assertTrue(registry.isSuperseded(laptop));
        assertFalse(registry.isSuperseded(tablet));
        assertFalse(registry.isSuperseded(otherUser));
    }
}
