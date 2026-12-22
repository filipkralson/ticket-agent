FROM maven:3.10.2-eclipse-temurin-25 AS build
WORKDIR /build
COPY pom.xml ./
COPY src/main ./src/main
RUN --mount=type=cache,target=/root/.m2/repository mvn -B -q -ntp -DskipTests package
# Libraries in their own layer, so that a code change does not ship them again.
RUN java -Djarmode=tools -jar target/app.jar extract --layers --launcher --destination layers

# Only on request: docker build --target test --output type=cacheonly backend
FROM build AS test
COPY src/test ./src/test
RUN --mount=type=cache,target=/root/.m2/repository mvn -B -q -ntp test

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /build/layers/dependencies/ ./
COPY --from=build /build/layers/spring-boot-loader/ ./
COPY --from=build /build/layers/snapshot-dependencies/ ./
COPY --from=build /build/layers/application/ ./
RUN install -d -o 1000 -g 1000 data  # a new volume inherits the owner of the folder
USER 1000:1000
ENTRYPOINT ["java", "-Xmx512m", "--enable-native-access=ALL-UNNAMED", "org.springframework.boot.loader.launch.JarLauncher"]
