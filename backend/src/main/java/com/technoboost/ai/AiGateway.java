package com.technoboost.ai;

import com.technoboost.system.SettingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Chooses LIVE or DEMO mode. LIVE needs both a configured provider (API key in
 * the environment) and the administrator setting that authorises sending
 * client data to an external AI service. Anything else is DEMO, and every
 * response says so.
 */
@Service
@RequiredArgsConstructor
public class AiGateway {

    private final AiProperties props;
    private final List<AiProvider> providers;
    private final SettingService settings;

    public record Status(String mode, String provider, String model, boolean providerConfigured,
                         boolean externalSharingAuthorised, String reason) {
        public boolean live() {
            return "LIVE".equals(mode);
        }
    }

    public AiProvider provider() {
        String want = props.provider() == null ? "anthropic" : props.provider().trim().toLowerCase();
        return providers.stream().filter(p -> p.id().equals(want)).findFirst().orElse(null);
    }

    public Status status() {
        AiProvider p = provider();
        boolean sharing = settings.getBool(SettingService.AI_EXTERNAL_SHARING, false);
        if (p == null) {
            return new Status("DEMO", props.provider(), null, false, sharing,
                    "No AI provider selected (AI_PROVIDER=" + props.provider() + ")");
        }
        if (!p.configured()) {
            return new Status("DEMO", p.id(), p.model(), false, sharing,
                    "No credentials for " + p.id() + " in the server environment");
        }
        if (!sharing) {
            return new Status("DEMO", p.id(), p.model(), true, false,
                    "An administrator has not authorised sending client data to an external AI service (setting "
                            + SettingService.AI_EXTERNAL_SHARING + ")");
        }
        return new Status("LIVE", p.id(), p.model(), true, true, "Live " + p.id() + " integration");
    }
}
