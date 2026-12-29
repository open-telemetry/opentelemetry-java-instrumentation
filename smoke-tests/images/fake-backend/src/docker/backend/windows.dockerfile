FROM eclipse-temurin:21.0.13.1_2-jdk-windowsservercore-ltsc2022@sha256:9241591614a7cf1f4cd00dfe63ca9c80593651496c22bb917984fa69c9d43bbd
COPY fake-backend.jar /fake-backend.jar
CMD ["java", "-jar", "/fake-backend.jar"]
