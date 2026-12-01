package ch.bonflow.discovery;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({DiscoveryProperties.class, ConnectProperties.class})
class DiscoveryConfiguration {
}
