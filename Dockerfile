# syntax=docker/dockerfile:1

# 네 애플리케이션(시연 서비스 포함)이 같은 Dockerfile을 쓰고, 빌드 인자 MODULE로 하위 프로젝트를 고른다.
# Spring Boot 공식 문서(Container Images > Dockerfiles)의 계층 추출 방식을 따르되,
# JDK 없이 Docker만으로 이미지를 만들 수 있도록 Gradle 빌드 단계를 앞에 더했다.

# 1단계: Gradle로 실행 가능한 jar를 만든다. 캐시 마운트로 다시 빌드할 때 Gradle과 의존성을 새로 받지 않는다
FROM bellsoft/liberica-openjdk-debian:21 AS build
ARG MODULE
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY company-portal/build.gradle company-portal/
COPY company-portal/src/main company-portal/src/main
COPY books-sso/build.gradle books-sso/
COPY books-sso/src/main books-sso/src/main
COPY books-service/build.gradle books-service/
COPY books-service/src/main books-service/src/main
COPY sso-demo/build.gradle sso-demo/
COPY sso-demo/src/main sso-demo/src/main
RUN --mount=type=cache,target=/root/.gradle ./gradlew :${MODULE}:bootJar --no-daemon

# 2단계: jar를 의존성, 로더, 애플리케이션 계층으로 푼다. 코드만 바뀌면 마지막 계층만 바뀐다
FROM bellsoft/liberica-openjre-debian:21-cds AS builder
ARG MODULE
WORKDIR /builder
COPY --from=build /workspace/${MODULE}/build/libs/*.jar application.jar
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

# 3단계: 실행 이미지. 권한이 필요 없으므로 고정 UID의 일반 사용자로 실행한다
FROM bellsoft/liberica-openjre-debian:21-cds
RUN groupadd --system --gid 10001 app \
 && useradd --system --uid 10001 --gid app --no-log-init app
WORKDIR /application
COPY --from=builder /builder/extracted/dependencies/ ./
COPY --from=builder /builder/extracted/spring-boot-loader/ ./
COPY --from=builder /builder/extracted/snapshot-dependencies/ ./
COPY --from=builder /builder/extracted/application/ ./
# company-portal의 서명 키 파일을 둘 곳. 이름 있는 볼륨을 처음 붙이면 이 폴더의 소유자를 물려받는다
RUN mkdir data && chown app:app data
USER app
ENTRYPOINT ["java", "-jar", "application.jar"]
