# syntax=docker/dockerfile:1
# The UK world's images, built from the repo root: docker compose -f deploy/uk/compose.yml build
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.gradle \
    cp deploy/uk/world.yml game.yml \
    && chmod +x gradlew \
    && ./gradlew :or-cache:freshCache :or-cache:mergePluginGamevals :server:app:shadowJar generateRsa --no-daemon \
        -Dorg.gradle.jvmargs=-Xmx3g -Pkotlin.compiler.execution.strategy=in-process --max-workers=2 \
    && rm -rf .data/raw-cache .data/postgres .data/recordings .data/*.flag \
    && mkdir -p /out/relay && javac -d /out/relay web/relay/WsRelay.java

FROM eclipse-temurin:21-jre-noble AS game
RUN useradd --system --uid 10001 --home-dir /srv/tob --create-home tob
WORKDIR /srv/tob
RUN mkdir -p /srv/tob/state && chown tob:tob /srv/tob/state
COPY --from=build --chown=tob:tob /src/server/app/build/libs/server.jar /src/game.yml ./
COPY --from=build --chown=tob:tob /src/.data ./.data
COPY --from=build /out/relay /opt/relay
COPY --chmod=755 deploy/uk/entrypoint.sh /usr/local/bin/entrypoint.sh
USER tob
EXPOSE 43594 43595
ENTRYPOINT ["/usr/local/bin/entrypoint.sh"]

FROM node:22-alpine AS cache
COPY web/client/scripts/cache-host.mjs /opt/cache-host.mjs
COPY --from=build /src/.data/cache/LIVE /srv/cache
USER node
EXPOSE 8090
ENTRYPOINT ["node", "/opt/cache-host.mjs", "/srv/cache", "8090"]
