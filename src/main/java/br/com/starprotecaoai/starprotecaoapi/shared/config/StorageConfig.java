package br.com.starprotecaoai.starprotecaoapi.shared.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.storage")
public class StorageConfig {
    private String bucket;
    private String region;
    private String accessKey;
    private String secretKey;
    private String endpoint;
}
