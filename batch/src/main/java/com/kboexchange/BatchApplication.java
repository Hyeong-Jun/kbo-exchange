package com.kboexchange;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 스케줄러 서버. 경기 결과 수집, 정산, 일간 스냅샷, 웹 푸시 발송이 여기서 돈다.
 * api 서버와 같은 DB를 쓰고, 정산은 트랜잭션 하나로 끝낸다. 사용자 API는 내지 않는다.
 * batch 모듈의 코드는 com.kboexchange.batch 아래에 둔다.
 */
@SpringBootApplication
public class BatchApplication {

    public static void main(String[] args) {
        SpringApplication.run(BatchApplication.class, args);
    }
}
