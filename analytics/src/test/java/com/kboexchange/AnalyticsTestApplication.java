package com.kboexchange;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * analytics 모듈 테스트용 부트 설정. 운영 코드에는 없다. com.kboexchange 에 두어 domain 과 analytics 의 빈을 함께 찾는다.
 * 실제 서버는 api, batch 모듈이 띄운다.
 */
@SpringBootApplication
public class AnalyticsTestApplication {
}
