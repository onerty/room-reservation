"""실행 진입점: `uv run uvicorn settlement.main:app --port 8086 --no-access-log`.

설정은 시작할 때(lifespan) 환경 변수에서 읽으므로, 이 모듈을 가져오기만 해서는 DB에 접속하지 않습니다.
"""

from settlement.startup import create_app

app = create_app()
