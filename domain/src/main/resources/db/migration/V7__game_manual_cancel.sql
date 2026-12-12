-- 운영자가 수동으로 취소한 경기 표시. 수집기가 출처의 같은 날 상태로 취소를 되돌리지 않게 한다
-- (docs/api/settlement.md '수집 포트'). 출처가 다른 날로 옮기면(다시 치르는 경기) 수집기가 지우고 새 일정으로 받는다.
ALTER TABLE tb_games
    ADD COLUMN manual_canceled_at DATETIME(6) NULL COMMENT '운영자가 수동으로 취소한 시각(UTC). NULL 이면 수동 취소 아님. 출처가 날짜를 옮기면 지운다' AFTER settled_at;
