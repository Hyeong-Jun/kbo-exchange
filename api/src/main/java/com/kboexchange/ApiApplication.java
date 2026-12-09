package com.kboexchange;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 사용자 화면이 부르는 HTTP 서버. 기본 패키지 com.kboexchange에 두어
 * domain, analytics 모듈의 빈·엔티티·리포지토리를 추가 설정 없이 함께 찾는다.
 * api 모듈의 코드는 com.kboexchange.api 아래에 둔다.
 */
@SpringBootApplication
public class ApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiApplication.class, args);
    }
}
