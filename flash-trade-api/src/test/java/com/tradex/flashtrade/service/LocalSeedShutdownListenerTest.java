package com.tradex.flashtrade.service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class LocalSeedShutdownListenerTest {

    @Test
    void closesWhenFrontendTestUserSeedIsEnabled() {
        ConfigurableApplicationContext context = mock(ConfigurableApplicationContext.class);
        ApplicationReadyEvent event = mock(ApplicationReadyEvent.class);

        new LocalSeedShutdownListener(context, true, false).onApplicationEvent(event);

        verify(context).close();
    }

    @Test
    void closesWhenAdminPasswordResetIsEnabled() {
        ConfigurableApplicationContext context = mock(ConfigurableApplicationContext.class);
        ApplicationReadyEvent event = mock(ApplicationReadyEvent.class);

        new LocalSeedShutdownListener(context, false, true).onApplicationEvent(event);

        verify(context).close();
    }

    @Test
    void remainsOpenWhenNoOneOffTaskIsEnabled() {
        ConfigurableApplicationContext context = mock(ConfigurableApplicationContext.class);
        ApplicationReadyEvent event = mock(ApplicationReadyEvent.class);

        new LocalSeedShutdownListener(context, false, false).onApplicationEvent(event);

        org.mockito.Mockito.verifyNoInteractions(context);
    }
}
