pipeline {
    agent any

    environment {
        JAVA_TOOL_OPTIONS = '-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8'
    }

    options {
        skipDefaultCheckout()
    }

    parameters {
        choice(
            name: 'DELIVERY_MODE',
            choices: ['day', 'night'],
            description: 'Режим сборки приложения.'
        )

        choice(
            name: 'APP_ENV',
            choices: ['dev', 'test'],
            description: 'Окружение приложения для проверки ЛР7.'
        )
    }

    stages {
        stage('Checkout') {
            steps {
                checkout scm
            }
        }

        stage('Validate Parameters') {
            steps {
                script {
                    if (!(params.APP_ENV in ['dev', 'test'])) {
                        error('Unsupported APP_ENV')
                    }

                    if (!(params.DELIVERY_MODE in ['day', 'night'])) {
                        error('Unsupported DELIVERY_MODE')
                    }
                }
            }
        }

        stage('Build') {
            steps {
                withEnv([
                    "PATH+MAVEN=D:\\Programs\\Maven\\apache-maven-3.9.16\\bin"
                ]) {
                    bat(encoding: 'UTF-8', script: '@echo off\r\nchcp 65001 >nul\r\nmvn clean compile')
                }
            }
        }

        stage('Static Analysis') {
            steps {
                withEnv([
                    "PATH+MAVEN=D:\\Programs\\Maven\\apache-maven-3.9.16\\bin"
                ]) {
                    bat(encoding: 'UTF-8', script: '@echo off\r\nchcp 65001 >nul\r\nmvn checkstyle:check')
                }
            }
        }

        stage('Test') {
            steps {
                withEnv([
                    "PATH+MAVEN=D:\\Programs\\Maven\\apache-maven-3.9.16\\bin"
                ]) {
                    bat(encoding: 'UTF-8', script: '@echo off\r\nchcp 65001 >nul\r\nmvn test')
                }
            }
        }

        stage('Package') {
            steps {
                withEnv([
                    "PATH+MAVEN=D:\\Programs\\Maven\\apache-maven-3.9.16\\bin"
                ]) {
                    script {
                        if (params.DELIVERY_MODE == 'night') {
                            bat(encoding: 'UTF-8', script: '@echo off\r\nchcp 65001 >nul\r\nmvn package -DskipTests -Pnight')
                        } else {
                            bat(encoding: 'UTF-8', script: '@echo off\r\nchcp 65001 >nul\r\nmvn package -DskipTests')
                        }
                    }
                }

                echo "Параметр DELIVERY_MODE = ${params.DELIVERY_MODE}"
            }
        }

        stage('Configuration Check and Demo') {
            steps {
                script {
                    def jarName = params.DELIVERY_MODE == 'night'
                        ? 'target/food-delivery-night-1.0-SNAPSHOT.jar'
                        : 'target/food-delivery-1.0-SNAPSHOT.jar'

                    withEnv([
                        "APP_ENV=${params.APP_ENV}",
                        "APP_JAR=${jarName}"
                    ]) {
                        withCredentials([
                            string(
                                credentialsId: 'food-delivery-admin-promo',
                                variable: 'ADMIN_PROMO_TOKEN'
                            )
                        ]) {
                            bat(encoding: 'UTF-8', script: '''
@echo off
chcp 65001 >nul
java "-Dapp.config=config/%APP_ENV%.properties" -jar "%APP_JAR%" --config-demo
''')
                        }
                    }
                }
            }
        }
    }

    post {
        always {
            junit(
                testResults: 'target/surefire-reports/TEST-*.xml',
                allowEmptyResults: true
            )
        }

        success {
            archiveArtifacts(
                artifacts: 'target/food-delivery*.jar',
                fingerprint: true
            )
        }
    }
}