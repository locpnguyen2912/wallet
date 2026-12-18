// nexxo-fp: 64b2936a
package com.nexxo.wallet;

import io.swagger.v3.oas.models.*;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.*;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class WalletApplication {
    public static void main(String[] args) {
        SpringApplication.run(WalletApplication.class, args);
    }

    @Bean
    OpenAPI walletApi() {
        return new OpenAPI().info(new Info().title("Wallet").version("1.0")
                .description("Amounts are integer USD cents. Enter 1 for X-Wallet. Use a fresh UUID per payment, reusing it on retry."))
                .components(new Components()
                    .addSecuritySchemes("X-Wallet", new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                        .name("X-Wallet").in(SecurityScheme.In.HEADER))
                    .addSecuritySchemes("credentials", new SecurityScheme().type(SecurityScheme.Type.HTTP)
                        .scheme("bearer").bearerFormat("JWT")));
    }

    @Bean
    OpenApiCustomizer requirements() {
        return api -> api.getPaths().forEach((path, item) -> item.readOperations().forEach(operation -> {
            var headers = new SecurityRequirement().addList("X-Wallet");
            if (!path.matches("/api/(register|login|refresh|logout)")) headers.addList("credentials");
            operation.addSecurityItem(headers);
        }));
    }
}
