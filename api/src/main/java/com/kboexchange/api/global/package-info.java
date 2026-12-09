/**
 * api 모듈 공통. 설정, 예외 처리, 필터, 인터셉터를 둔다.
 * 화면별 코드는 com.kboexchange.api.{user, league, market, order, ...}.{controller | dto | service} 아래에 둔다.
 * 컨트롤러는 리포지토리를 직접 부르지 않는다(ArchUnit으로 확인).
 */
package com.kboexchange.api.global;
