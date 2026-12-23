FROM eclipse-temurin:17-jre
ENV LC_ALL=C.UTF-8
RUN useradd --system --no-create-home campus-event && install -d -o campus-event -m 700 /data
COPY server.sh /opt/campus-event/
COPY app /opt/campus-event/app
USER campus-event
WORKDIR /opt/campus-event
VOLUME /data
EXPOSE 8443
CMD ["sh", "server.sh", "/data", "8443"]
