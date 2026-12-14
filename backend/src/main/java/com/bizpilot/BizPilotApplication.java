package com.bizpilot;

import com.bizpilot.common.BusinessDateUtils;
import com.bizpilot.security.RateLimitProperties;
import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@EnableConfigurationProperties(RateLimitProperties.class)
public class BizPilotApplication {

  public static void main(String[] args) {
    SpringApplication.run(BizPilotApplication.class, args);
  }

  @Bean
  public Clock bizPilotClock() {
    return Clock.system(BusinessDateUtils.BUSINESS_ZONE);
  }
}
