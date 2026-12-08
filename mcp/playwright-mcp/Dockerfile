FROM mcr.microsoft.com/playwright/mcp:v0.0.86@sha256:2dfc17e08e8db54678ec965ce9ffb4100be0aa68135774d761bac9035ceb6668
# Inherits the official tini/headless/Chromium/no-sandbox entrypoint, synthetic fixture only.
USER 1000:1000
COPY network-check.cjs /app/req001-network-check.cjs
WORKDIR /tmp
