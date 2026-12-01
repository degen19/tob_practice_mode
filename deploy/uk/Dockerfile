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
    && cp -a .data/cache "$kept/cache" && cp -a .data/gamevals-binary "$kept/gamevals-binary" \
    && cp -a api/generated/src "$kept/generated" && touch "$kept/ready" \
    && rm -rf .data/raw-cache .data/postgres .data/recordings .data/*.flag \
    && mkdir -p /out/relay && javac -d /out/relay web/relay/WsRelay.java \
    && mkdir -p /out/agent && javac -d /out/agent tools/hotfix-agent/src/org/rsmod/hotfix/HotfixAgent.java \
    && printf 'Premain-Class: org.rsmod.hotfix.HotfixAgent\nCan-Redefine-Classes: true\n' > /out/agent.mf \
    && jar cfm /out/hotfix-agent.jar /out/agent.mf -C /out/agent .

# A hotfix's build: the code only, against the cache and generated tables the last release kept (release.sh hotfix
# refuses anything that changes those). Exported as a bare server.jar with --target hotfix-out.
FROM eclipse-temurin:21-jdk-noble AS hotfix
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.gradle --mount=type=cache,target=/stash \
    cp deploy/uk/world.yml game.yml \
    && chmod +x gradlew \
    && rev=$(sed -n 's/^revision: *//p' game.yml) && kept=/stash/cache-$rev \
    && { [ -f "$kept/ready" ] && [ -d "$kept/generated" ] || { echo "nothing kept from a release yet: release once first"; exit 1; }; } \
    && mkdir -p .data/cache .data/gamevals-binary api/generated/src \
    && cp -a "$kept/cache/." .data/cache/ && cp -a "$kept/gamevals-binary/." .data/gamevals-binary/ \
    && cp -a "$kept/generated/." api/generated/src/ \
    && ./gradlew :server:app:shadowJar --no-daemon -Dorg.gradle.jvmargs=-Xmx3g \
        -Pkotlin.compiler.execution.strategy=in-process --max-workers=2 \
    && mkdir -p /out && cp server/app/build/libs/server.jar /out/server.jar

FROM scratch AS hotfix-out
COPY --from=hotfix /out/server.jar /server.jar

# The JetBrains Runtime: OpenJDK 21 that can also redefine classes structurally (-XX:+AllowEnhancedClassRedefinition),
# so a hotfix can add methods and classes, not only change method bodies.
FROM ubuntu:noble AS jbr
ADD https://cache-redirector.jetbrains.com/intellij-jbr/jbr-21.0.8-linux-x64-b1038.73.tar.gz /tmp/jbr.tgz
RUN echo "8083809defe27fca376d03d1b127a43f1b70807216903429cfc8a5bdd91d0f76a57803fb5ec40e165f214eeac95cd740dc64d8a2cb76e623896ca7b4ef96a018  /tmp/jbr.tgz" | sha512sum -c \
    && mkdir -p /opt/jbr && tar xzf /tmp/jbr.tgz -C /opt/jbr --strip-components=1 && rm /tmp/jbr.tgz

FROM ubuntu:noble AS game
COPY --from=jbr /opt/jbr /opt/jbr
ENV JAVA_HOME=/opt/jbr PATH=/opt/jbr/bin:$PATH
RUN useradd --system --uid 10001 --home-dir /srv/tob --create-home tob
WORKDIR /srv/tob
RUN mkdir -p /srv/tob/state && chown tob:tob /srv/tob/state
COPY --from=build --chown=tob:tob /src/server/app/build/libs/server.jar /src/game.yml /out/hotfix-agent.jar ./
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
