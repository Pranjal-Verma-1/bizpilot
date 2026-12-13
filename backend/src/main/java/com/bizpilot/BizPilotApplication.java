package com.bizpilot;

import com.bizpilot.common.BusinessDateUtils;
import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class BizPilotApplication {

  public static void main(String[] args) {
    SpringApplication.run(BizPilotApplication.class, args);
  }

  @Bean
  public Clock bizPilotClock() {
    return Clock.system(BusinessDateUtils.BUSINESS_ZONE);
  }
}
