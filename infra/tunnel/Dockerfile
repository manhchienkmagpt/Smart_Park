FROM python:3.13.1-slim
ARG TARGETARCH=amd64

RUN addgroup --system --gid 1001 tunnel \
 && adduser --system --uid 1001 --ingroup tunnel tunnel \
 && python -c "import urllib.request; urllib.request.urlretrieve('https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-${TARGETARCH}', '/usr/local/bin/cloudflared')" \
 && chmod 0755 /usr/local/bin/cloudflared

USER 1001:1001
ENTRYPOINT ["/usr/local/bin/cloudflared"]
