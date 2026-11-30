ARG BASE_IMAGE=postgres:17-alpine
FROM ${BASE_IMAGE}
RUN apk upgrade --no-cache
