FROM python:3.13-slim
COPY --from=ghcr.io/astral-sh/uv:0.14.0 /uv /usr/local/bin/uv
ENV UV_LINK_MODE=copy UV_PYTHON_DOWNLOADS=never PYTHONUNBUFFERED=1 PATH=/evals/.venv/bin:$PATH
WORKDIR /evals
COPY pyproject.toml uv.lock ./
RUN uv sync --locked --no-cache
COPY server.py ./
COPY data ./data
COPY evaluators ./evaluators
USER 1000:1000
CMD ["python", "server.py"]
