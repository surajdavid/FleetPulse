package com.FleetPulse.platform.api;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.OAuthFlow;
import io.swagger.v3.oas.annotations.security.OAuthFlows;
import io.swagger.v3.oas.annotations.security.OAuthScope;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
		info = @Info(title = "FleetPulse API", version = "v1", description = "FleetPulse business API."),
		security = @SecurityRequirement(name = "fleetpulseOAuth", scopes = {"openid"}))
@SecurityScheme(
		name = "fleetpulseOAuth",
		type = SecuritySchemeType.OAUTH2,
		flows = @OAuthFlows(authorizationCode = @OAuthFlow(
			authorizationUrl = "http://localhost:8081/realms/fleetpulse/protocol/openid-connect/auth",
			tokenUrl = "http://localhost:8081/realms/fleetpulse/protocol/openid-connect/token",
			scopes = @OAuthScope(name = "openid", description = "Sign in to FleetPulse"))))
public class OpenApiConfiguration { }
