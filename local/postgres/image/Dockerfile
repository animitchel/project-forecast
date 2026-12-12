FROM postgres:18.7-trixie@sha256:64c8b0d31e4ab6ea665e8426ea406a94bf52de3c05b3a4a8bf713704eefa9328

# Only this archived source may outlive Valid-Until. Require both Debian's
# signature and the reviewed InRelease hash before installing any packages.
RUN set -eu; \
    echo 'deb [signed-by=/usr/share/keyrings/debian-archive-keyring.pgp check-valid-until=no] http://snapshot.debian.org/archive/debian-security/20261211T041510Z/ trixie-security main' > /tmp/security.list; \
    echo 'Dir::Etc::sourcelist "/tmp/security.list"; Dir::Etc::sourceparts "-";' > /tmp/security.conf; \
    export APT_CONFIG=/tmp/security.conf DEBIAN_FRONTEND=noninteractive; \
    apt-get update --error-on=any; \
    echo "02212ec734c6e1cc936537adf6437f2e79da9445cfddd0bb27e6b506153912ad  $(echo /var/lib/apt/lists/*_InRelease)" | sha256sum -c -; \
    apt-get install -y --only-upgrade --no-install-recommends \
        libc6 libc-bin libc-l10n locales login.defs passwd \
        libssl3t64 openssl openssl-provider-legacy libzstd1 zstd; \
    rm -rf /var/lib/apt/lists/* /tmp/security.list /tmp/security.conf
