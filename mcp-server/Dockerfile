# swapve MCP 서버 이미지 — Glama 같은 MCP 목록이 서버를 직접 띄워 도구를 점검할 때 쓴다.
#
#   docker build -f mcp-server/Dockerfile -t swapve-mcp .
#   docker run -i --rm swapve-mcp
#
# 저장소 루트를 빌드 컨텍스트로 쓴다 — mcp-server 는 station-sim · ocpp-core · swap-domain 소스가
# 함께 있어야 빌드된다. stdio 서버라 포트를 열지 않는다. 컨테이너 안에서 run_swap 으로 호스트의
# CSMS 에 붙으려면 localhost 대신 host.docker.internal 을 쓴다.

FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY . .
# Windows 에서 받은 작업 사본은 gradlew 가 CRLF 라 리눅스 셸이 읽지 못한다. 줄 끝을 고쳐 둔다.
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew --no-daemon :mcp-server:installDist

FROM eclipse-temurin:17-jre
COPY --from=build /src/mcp-server/build/install/swapve-mcp /opt/swapve-mcp
ENTRYPOINT ["/opt/swapve-mcp/bin/swapve-mcp"]
