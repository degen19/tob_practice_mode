# syntax=docker/dockerfile:1
# The UK world's images, built from the repo root: docker compose -f deploy/uk/compose.yml build
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /src
COPY . .
# The cache is built from scratch once per revision and kept in a build-cache mount; later builds update it in place
# (buildCache repacks only what changed), so a code-only release doesn't download and pack the whole cache again.
# The cache build also writes api/generated, which the server compiles against, so it gets a Gradle run of its own first.
RUN --mount=type=cache,target=/root/.gradle --mount=type=cache,target=/stash \
    cp deploy/uk/world.yml game.yml \
    && chmod +x gradlew \
    && rev=$(sed -n 's/^revision: *//p' game.yml) && kept=/stash/cache-$rev \
    && if [ -f "$kept/ready" ]; then \
        mkdir -p .data/cache .data/gamevals-binary \
        && cp -a "$kept/cache/." .data/cache/ && cp -a "$kept/gamevals-binary/." .data/gamevals-binary/ \
        && cache=:or-cache:buildCache; \
    else cache=:or-cache:freshCache; fi \
    && opts="--no-daemon -Dorg.gradle.jvmargs=-Xmx3g -Pkotlin.compiler.execution.strategy=in-process --max-workers=2" \
    && ./gradlew $cache :or-cache:mergePluginGamevals $opts \
    && ./gradlew :server:app:shadowJar generateRsa $opts \
    && rm -rf "$kept" && mkdir -p "$kept" \
    && cp -a .data/cache "$kept/cache" && cp -a .data/gamevals-binary "$kept/gamevals-binary" && touch "$kept/ready" \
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
COPY web/client/scripts/cache-host.mjs web/client/scripts/defrag-cache.mjs /opt/
COPY --from=build /src/.data/cache/LIVE /tmp/cache-built
# the browser client fetches dat2 in ranges that assume each group is one contiguous run of sectors
RUN node /opt/defrag-cache.mjs /tmp/cache-built /srv/cache && rm -rf /tmp/cache-built
USER node
EXPOSE 8090
ENTRYPOINT ["node", "/opt/cache-host.mjs", "/srv/cache", "8090"]
