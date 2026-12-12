package com.FleetPulse.platform.security;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfiguration {
	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		return http
				.csrf(csrf -> csrf.disable())
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(authorize -> authorize
						.requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll()
						.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/v1/tenants").hasAuthority("SCOPE_platform:admin")
						.requestMatchers(HttpMethod.PATCH, "/api/v1/tenants/*/status").hasAuthority("SCOPE_platform:admin")
						.requestMatchers(HttpMethod.POST, "/api/v1/tenants/*/members").hasAuthority("SCOPE_tenants:members:write")
						.requestMatchers(HttpMethod.GET, "/api/v1/customers/**").hasAuthority("SCOPE_customers:read")
						.requestMatchers(HttpMethod.POST, "/api/v1/customers").hasAuthority("SCOPE_customers:write")
						.requestMatchers(HttpMethod.PATCH, "/api/v1/customers/**").hasAuthority("SCOPE_customers:write")
						.requestMatchers(HttpMethod.POST, "/api/v1/customers/*/addresses/**").hasAuthority("SCOPE_customers:write")
						.requestMatchers(HttpMethod.PATCH, "/api/v1/customers/*/addresses/**").hasAuthority("SCOPE_customers:write")
						.requestMatchers(HttpMethod.DELETE, "/api/v1/customers/*/addresses/**").hasAuthority("SCOPE_customers:write")
						.requestMatchers(HttpMethod.POST, "/api/v1/orders").hasAuthority("SCOPE_orders:write")
						.requestMatchers(HttpMethod.GET, "/api/v1/orders/**").hasAuthority("SCOPE_orders:read")
						.requestMatchers(HttpMethod.POST, "/api/v1/shipments/*/cancel").hasAuthority("SCOPE_orders:write")
						.requestMatchers(HttpMethod.POST, "/api/v1/warehouses").hasAuthority("SCOPE_inventory:write")
						.requestMatchers(HttpMethod.GET, "/api/v1/warehouses/**").hasAuthority("SCOPE_inventory:read")
						.requestMatchers(HttpMethod.POST, "/api/v1/warehouses/*/stock-adjustments").hasAuthority("SCOPE_inventory:write")
						.requestMatchers(HttpMethod.POST, "/api/v1/inventory/reservations").hasAuthority("SCOPE_inventory:write")
						.requestMatchers(HttpMethod.DELETE, "/api/v1/inventory/reservations/**").hasAuthority("SCOPE_inventory:write")
						.requestMatchers(HttpMethod.POST, "/api/v1/payments").hasAuthority("SCOPE_payments:write")
						.requestMatchers(HttpMethod.GET, "/api/v1/payments/**").hasAuthority("SCOPE_payments:read")
						.requestMatchers(HttpMethod.GET, "/api/v1/delivery-partners/**").hasAuthority("SCOPE_delivery:read")
						.requestMatchers(HttpMethod.POST, "/api/v1/delivery-partners").hasAuthority("SCOPE_delivery:write")
						.requestMatchers(HttpMethod.POST, "/api/v1/shipments/*/assignments").hasAuthority("SCOPE_delivery:write")
						.requestMatchers(HttpMethod.PATCH, "/api/v1/delivery-assignments/**").hasAuthority("SCOPE_delivery:write")
						.requestMatchers(HttpMethod.POST, "/api/v1/delivery-assignments/**").hasAuthority("SCOPE_delivery:write")
						.requestMatchers(HttpMethod.POST, "/api/v1/tracking/location-updates").hasAuthority("SCOPE_tracking:write")
						.requestMatchers(HttpMethod.GET, "/api/v1/shipments/*/tracking").hasAuthority("SCOPE_tracking:read")
						.anyRequest().authenticated())
				.oauth2ResourceServer(resourceServer -> resourceServer.jwt(jwt ->
						jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
				.build();
	}

	@Bean
	Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter() {
		JwtGrantedAuthoritiesConverter scopeAuthorities = new JwtGrantedAuthoritiesConverter();
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(jwt -> {
			Set<GrantedAuthority> authorities = new LinkedHashSet<>(scopeAuthorities.convert(jwt));
			Object realmAccessClaim = jwt.getClaim("realm_access");
			if (realmAccessClaim instanceof Map<?, ?> realmAccess
					&& realmAccess.get("roles") instanceof Collection<?> roles) {
				for (Object role : roles) {
					if (role instanceof String roleName && !roleName.isBlank()) {
						authorities.add(new SimpleGrantedAuthority("SCOPE_" + roleName));
					}
				}
			}
			return authorities;
		});
		return converter;
	}
}
