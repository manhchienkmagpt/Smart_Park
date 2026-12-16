# syntax=docker/dockerfile:1

# --- Build stage: cài dependency vào virtualenv ---
FROM python:3.13.1-slim AS build
WORKDIR /src
RUN python -m venv /opt/venv
ENV PATH="/opt/venv/bin:$PATH" \
    PIP_DISABLE_PIP_VERSION_CHECK=1
RUN --mount=type=bind,source=requirements.txt,target=requirements.txt \
    --mount=type=cache,target=/root/.cache/pip \
    pip install --no-compile -r requirements.txt

# --- Runtime stage: image chạy production, user không phải root ---
FROM python:3.13.1-slim AS runtime
WORKDIR /app
RUN addgroup --system --gid 1001 appgroup && \
    adduser --system --uid 1001 --ingroup appgroup appuser && \
    mkdir -p /keys /certs && chown 1001:1001 /keys /certs
COPY --from=build --chown=1001:1001 /opt/venv /opt/venv
COPY --chown=1001:1001 alembic.ini start.sh ./
RUN sed -i 's/\r$//' /app/start.sh && chmod +x /app/start.sh
COPY --chown=1001:1001 alembic ./alembic
COPY --chown=1001:1001 app ./app
ENV PATH="/opt/venv/bin:$PATH" \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1
USER appuser
EXPOSE 8000
LABEL org.opencontainers.image.title="park-api" \
      org.opencontainers.image.description="Smart amusement park API (ATBM Team8)"
ENTRYPOINT ["sh", "/app/start.sh"]

# --- Test stage: thêm pytest + mã test ---
FROM runtime AS test
USER root
RUN --mount=type=bind,source=requirements-dev.txt,target=requirements-dev.txt \
    --mount=type=bind,source=requirements.txt,target=requirements.txt \
    --mount=type=cache,target=/root/.cache/pip \
    pip install --no-compile -r requirements-dev.txt
COPY --chown=1001:1001 pytest.ini ./
COPY --chown=1001:1001 tests ./tests
USER appuser
ENTRYPOINT ["python", "-m", "pytest"]
