package com.example.webhook.common.validation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

/**
 * Validates webhook destination URLs and blocks SSRF targets (loopback, private, link-local, metadata IPs).
 * In local mode, http://localhost is explicitly allowed for local testing.
 */
@Component
public class WebhookUrlValidator {

    private static final Set<String> BLOCKED_HOSTNAMES = Set.of(
            "metadata.google.internal",
            "metadata.goog",
            "169.254.169.254"
    );

    private final boolean allowLocalhostHttp;

    public WebhookUrlValidator(@Value("${app.env:local}") String appEnv) {
        this.allowLocalhostHttp = "local".equalsIgnoreCase(appEnv);
    }

    public String validateAndNormalize(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Webhook URL is required");
        }

        URI uri;
        try {
            uri = new URI(rawUrl.trim());
        } catch (URISyntaxException ex) {
            throw new IllegalArgumentException("Webhook URL is malformed");
        }

        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Webhook URL must include a valid host");
        }
        if (uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("Webhook URL must not include user credentials");
        }

        String normalizedHost = host.toLowerCase(Locale.ROOT);
        if (BLOCKED_HOSTNAMES.contains(normalizedHost)) {
            throw new IllegalArgumentException("Webhook URL host is not allowed");
        }

        boolean isLocalhost = "localhost".equals(normalizedHost);
        if ("http".equals(scheme)) {
            if (!(allowLocalhostHttp && isLocalhost)) {
                throw new IllegalArgumentException("Only HTTPS URLs are allowed");
            }
            return uri.toString();
        }

        if (!"https".equals(scheme)) {
            throw new IllegalArgumentException("Unsupported URL scheme; only HTTPS is allowed");
        }

        validateResolvedAddresses(normalizedHost);
        return uri.toString();
    }

    /**
     * Resolves DNS and rejects private, loopback, link-local, or multicast IP addresses.
     */
    public void validateResolvedAddresses(String host) {
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            for (InetAddress address : addresses) {
                if (isDisallowedAddress(address)) {
                    throw new IllegalArgumentException("Webhook URL resolves to a restricted network address");
                }
            }
        } catch (UnknownHostException ex) {
            throw new IllegalArgumentException("Webhook URL host could not be resolved");
        }
    }

    private boolean isDisallowedAddress(InetAddress address) {
        return address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress();
    }
}
