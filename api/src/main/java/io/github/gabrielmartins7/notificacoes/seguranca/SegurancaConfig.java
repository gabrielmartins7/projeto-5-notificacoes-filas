package io.github.gabrielmartins7.notificacoes.seguranca;

import java.util.List;

import jakarta.servlet.DispatcherType;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Quem pode chamar o quê. Este serviço não tem usuários nem login: ele confia no token da CARTEIRA.
 * <pre>
 * 1. a pessoa entra na carteira           POST localhost:8080/login     recebe o token
 * 2. chama este serviço com ele           GET  localhost:8081/falhas
 * 3. este serviço busca a chave PÚBLICA   GET  localhost:8080/.well-known/jwks.json     uma vez, e guarda
 * 4. confere a assinatura e lê o papel    sem perguntar nada à carteira
 * </pre>
 * Os endereços estão no application.properties. Com a chave pública, dá para conferir um token, mas não para criar um.
 */
@Configuration
class SegurancaConfig {

	@Bean
	SecurityFilterChain regrasDeAcesso(HttpSecurity http) {
		return http
			.authorizeHttpRequests(regras -> regras
				// Vale a PRIMEIRA regra que casar. Quando algo dá 500, o Tomcat faz um pedido interno a /error.
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				.requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
				.requestMatchers("/falhas/**").hasRole("ADMIN")
				// Qualquer pessoa com login, mas só sobre o próprio celular: o AparelhoController usa o id do token.
				.requestMatchers("/aparelhos/**").authenticated()
				// Um endpoint novo nasce fechado até para o administrador: esquecer não abre nada.
				.anyRequest().denyAll())
			.oauth2ResourceServer(servidor -> servidor.jwt(jwt -> jwt.jwtAuthenticationConverter(papelDoToken())))
			// Sem sessão e sem CSRF, pelo mesmo motivo da carteira: cada pedido traz o próprio token, e não há cookie.
			.sessionManagement(sessao -> sessao.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.csrf(AbstractHttpConfigurer::disable)
			.build();
	}

	/**
	 * Traduz o {@code "papel": "ADMIN"} do token para o nome que o Spring usa, {@code ROLE_ADMIN}. O padrão dele procura
	 * outro campo ({@code scope}), e ninguém teria permissão nenhuma. Token sem papel, de uma versão antiga: sem acesso.
	 */
	private static JwtAuthenticationConverter papelDoToken() {
		JwtAuthenticationConverter conversor = new JwtAuthenticationConverter();
		conversor.setJwtGrantedAuthoritiesConverter(token -> {
			String papel = token.getClaimAsString("papel");
			return papel == null ? List.of() : List.of(new SimpleGrantedAuthority("ROLE_" + papel));
		});
		return conversor;
	}

}
