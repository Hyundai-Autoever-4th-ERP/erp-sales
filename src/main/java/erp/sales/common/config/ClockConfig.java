package erp.sales.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

// 현재 시각을 알려 주는 Clock (테스트에서는 고정 시각 Clock으로 바꿔 날짜를 고정한다)
@Configuration
public class ClockConfig {

    // 시간대는 쓰는 쪽(서비스의 업무 기준 시간대)에서 정한다
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}