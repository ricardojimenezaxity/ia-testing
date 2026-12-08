FROM liquibase/liquibase:5.0.2@sha256:32c10b8aa43534e704e533214e7b3f9d2898f3df01ac47b6e4a85358c53c836f
# Driver verified against Maven Central metadata; never copy runtime credentials.
RUN curl --fail --silent --show-error --location --output /liquibase/lib/postgresql.jar https://repo.maven.apache.org/maven2/org/postgresql/postgresql/42.7.8/postgresql-42.7.8.jar \
    && echo '2a32a9dcbc42d67a50ad3a0de5efd102c8d2be46720045f2cbd6689f160ab7c7  /liquibase/lib/postgresql.jar' | sha256sum --check --status
COPY --chown=1001:1001 changelog.xml cluster.xml helper.sh /liquibase/req005-bootstrap/
RUN sed -i 's/\r$//' /liquibase/req005-bootstrap/helper.sh \
    && /bin/sh -n /liquibase/req005-bootstrap/helper.sh
WORKDIR /liquibase/req005-bootstrap
USER 1001:1001
ENTRYPOINT ["/bin/sh", "/liquibase/req005-bootstrap/helper.sh"]
