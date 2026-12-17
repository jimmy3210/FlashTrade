package com.tradex.flashtrade.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("dev & local-seed")
public class LocalSeedShutdownListener implements ApplicationListener<ApplicationReadyEvent> {

    private static final Logger log = LoggerFactory.getLogger(LocalSeedShutdownListener.class);

    private final ConfigurableApplicationContext applicationContext;
    private final boolean frontendTestUserSeedEnabled;
    private final boolean adminPasswordResetEnabled;

    public LocalSeedShutdownListener(
            ConfigurableApplicationContext applicationContext,
            @Value("${app.local-seed.frontend-test-user.enabled:false}") boolean frontendTestUserSeedEnabled,
            @Value("${app.local-seed.admin-password-reset.enabled:false}") boolean adminPasswordResetEnabled) {
        this.applicationContext = applicationContext;
        this.frontendTestUserSeedEnabled = frontendTestUserSeedEnabled;
        this.adminPasswordResetEnabled = adminPasswordResetEnabled;
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        if (frontendTestUserSeedEnabled || adminPasswordResetEnabled) {
            log.info("Local one-off task completed; closing the application context");
            applicationContext.close();
        }
    }
}
