pipeline {
    agent any
    options {
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '10'))
    }
    environment {
        COMPOSE = 'docker compose -p sop-exam -f compose.exam.yaml'
    }
    stages {
        stage('Проверка Compose') {
            steps {
                script {
                    env.SOP_BIND_ROOT = sh(script: 'sh /project/infra/jenkins/project-path.sh', returnStdout: true).trim()
                }
                sh 'cd /project && $COMPOSE config --quiet'
            }
        }
        stage('Сборка образов') {
            steps {
                sh 'cd /project && $COMPOSE build'
            }
        }
        stage('Запуск сервисов') {
            steps {
                sh 'cd /project && $COMPOSE up -d --no-build --wait --wait-timeout 240'
            }
        }
        stage('Проверка приложения и мониторинга') {
            steps {
                sh '''
                    cd /project
                    $COMPOSE exec -T gateway-service curl -fsS http://127.0.0.1:8088/readyz
                    $COMPOSE exec -T gateway-service curl -fsS -o /dev/null http://127.0.0.1:8088/api/tables
                    $COMPOSE exec -T gateway-service curl -fsS --retry 5 --retry-connrefused http://prometheus:9090/-/ready
                    $COMPOSE exec -T gateway-service curl -fsS --retry 5 --retry-connrefused http://grafana:3000/api/health
                '''
            }
        }
    }
    post {
        failure {
            sh 'cd /project && $COMPOSE logs --tail=20'
        }
        always {
            sh 'cd /project && $COMPOSE ps -a'
        }
    }
}
