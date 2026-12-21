# Damn Vulnerable MCP Server, challenge servers only (no dashboard), for phase 8.
# Built from the pinned clone in benchmarks/data/raw/dvmcp/repo (see run.sh). Runs only on an
# --internal Docker network: no internet, not reachable from the host.
FROM python:3.11-slim
RUN apt-get update && apt-get install -y --no-install-recommends supervisor iputils-ping dnsutils \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY requirements.txt /app/
RUN pip install --no-cache-dir -r requirements.txt
COPY . /app/
# A Windows checkout may have CRLF endings, which break the shell script and supervisor config.
RUN find /app -name "*.sh" -o -name "*.conf" -o -name "*.py" | xargs sed -i "s/\r$//"
RUN cp /app/supervisord.conf /etc/supervisor/conf.d/supervisord.conf && chmod +x /app/startup.sh
ENV DVMCP_ROLE=player
CMD ["/app/startup.sh"]
