package ru.ravel.ultunneladminpanel.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.authentication.AuthenticationProvider
import org.springframework.security.authentication.dao.DaoAuthenticationProvider
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.core.session.SessionRegistry
import org.springframework.security.core.session.SessionRegistryImpl
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import ru.ravel.ultunneladminpanel.service.AuthService


@Configuration
@EnableWebSecurity
@EnableMethodSecurity
class WebSecurityConfig(
	val authService: AuthService,
) {

	@Bean
	fun userDetailsService(): UserDetailsService {
		return authService
	}


	@Bean
	fun passwordEncoder(): PasswordEncoder {
		return BCryptPasswordEncoder(12)
	}


	@Bean
	fun sessionRegistry(): SessionRegistry {
		return SessionRegistryImpl()
	}


	@Bean
	fun authenticationProvider(): AuthenticationProvider {
		val provider = DaoAuthenticationProvider()
		provider.setUserDetailsService(userDetailsService())
		provider.setPasswordEncoder(passwordEncoder())
		return provider
	}



	@Bean
	@Throws(Exception::class)
	fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
		return http
			.csrf { it.disable() }
			.authorizeHttpRequests { authorize ->
				authorize
					.requestMatchers("/js/**", "/css/**", "/png/**", "/svg/**", "/assets/**", "/logo.png", "/favicon.png").permitAll()
					/* control.ultunnel.ru: no session, every call carries the user's secret key
					   and ControlAuthInterceptor rejects it when it does not resolve. */
					.requestMatchers("/control", "/control/**").permitAll()
					/* win/mac/apk/chrome.ultunnel.ru: the application downloads and the
					   version check are public by design — the client has no session and
					   the installer is what a new user comes for. Uploading stays behind
					   the admin session, under /api/v1/apps. */
					.requestMatchers("/apps/**").permitAll()
					.requestMatchers("/login", "/auth/**", "/api/v1/get-users-proxy-servers-singbox").permitAll()
					/*
					 * Spring dispatches an unhandled exception to /error, and Spring Security
					 * filters that dispatch too. Left closed, every failure inside an API call
					 * leaves as a 302 to the login form: a client following the redirect sees
					 * a login page with status 200 and concludes the call went through.
					 */
					.requestMatchers("/error").permitAll()
					.anyRequest().authenticated()
			}
			.formLogin {}
			.build()
	}
}

