FROM docker:29-cli AS cli
FROM jenkins/jenkins:lts-jdk21

COPY --from=cli /usr/local/bin/docker /usr/local/bin/docker
COPY --from=cli /usr/local/libexec/docker/cli-plugins/ /usr/local/libexec/docker/cli-plugins/
RUN docker compose version && docker buildx version && command -v setpriv
RUN jenkins-plugin-cli --plugins workflow-aggregator pipeline-stage-view
COPY --chown=jenkins:jenkins init.groovy /usr/share/jenkins/ref/init.groovy.d/sop.groovy.override

# Группа сокета зависит от хоста. Сам Jenkins работает от пользователя jenkins.
USER root
ENTRYPOINT ["sh", "-c", "exec setpriv --reuid=jenkins --regid=jenkins --groups=$(stat -c %g /var/run/docker.sock) /usr/local/bin/jenkins.sh"]
