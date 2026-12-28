package com.krs.backend.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Component
public class KeepAliveScheduler {

    private static final Logger logger = LoggerFactory.getLogger(KeepAliveScheduler.class);

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Value("${app.keepalive.enabled:true}")
    private boolean enabled;

    @Value("${app.keepalive.url:https://krs-backend-uv4l.onrender.com/api/test/status}")
    private String keepAliveUrl;

    @Scheduled(
            fixedRateString = "${app.keepalive.fixed-rate-ms:600000}",
            initialDelayString = "${app.keepalive.initial-delay-ms:60000}"
    )
    public void pingServerStatus() {
        if (!enabled || keepAliveUrl == null || keepAliveUrl.trim().isEmpty()) {
            return;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(keepAliveUrl.trim()))
                    .timeout(Duration.ofSeconds(15))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            logger.info("Keep-alive ping at {} [thread={}] -> {} [HTTP {}]",
                    LocalDateTime.now(ZoneId.systemDefault()), Thread.currentThread(), keepAliveUrl, response.statusCode());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.warn("Keep-alive ping interrupted for {}", keepAliveUrl, e);
        } catch (IOException | IllegalArgumentException e) {
            logger.warn("Keep-alive ping failed for {}: {}", keepAliveUrl, e.getMessage());
        }
    }
}
