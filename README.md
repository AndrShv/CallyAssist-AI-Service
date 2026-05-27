# Cally Mobile AI Service

Cally Mobile AI Service is a microservice responsible for orchestrating AI-driven interactions within the Cally ecosystem. It leverages Google's Gemini AI to process user requests, manage chat history, and integrate with calendar and authentication services.

## Overview

The AI Service acts as the brain of the mobile application, processing natural language messages, making decisions (e.g., creating calendar events), and providing intelligent responses. It utilizes Redis for caching, MySQL for persistent chat history, and RabbitMQ for asynchronous post-processing.

## Technology Stack

- **Language:** Java 21
- **Framework:** Spring Boot 3.2.1
- **Build Tool:** Maven
- **Database:** MySQL 8.0 (Chat History)
- **Cache:** Redis (AI responses, event cache)
- **Messaging:** RabbitMQ (Post-processing)
- **AI Engine:** Google Gemini AI
- **Infrastructure:** Docker, Kubernetes (Minikube), AWS (planned/supported)

## Requirements

- JDK 21
- Maven 3.9+
- Docker & Docker Compose
- Kubernetes (optional, for K8s deployment)

## Setup & Run

### Local Development

1. **Clone the repository:**
   ```bash
   git clone <repo-url>
   cd Cally-Mobile-AI-Service
   ```

2. **Configure Environment Variables:**
   Create a `.env` file or export the variables listed in the [Environment Variables](#environment-variables) section.

3. **Run Infrastructure via Docker Compose:**
   ```bash
   docker-compose up -d
   ```
   This starts MySQL and Redis.

4. **Build and Run the Application:**
   ```bash
   mvn clean install
   mvn spring-boot:run
   ```
   The service will be available at `http://localhost:8084`.

### Docker Deployment

1. **Build the JAR:**
   ```bash
   mvn clean package -DskipTests
   ```

2. **Build Docker Image:**
   ```bash
   docker build -t ai-service:latest .
   ```

3. **Run Container:**
   ```bash
   docker run -p 8084:8084 --env-file .env ai-service:latest
   ```

### Kubernetes (Minikube)

Refer to `MinikubeBuildGuidance.txt` for detailed instructions on deploying to Minikube. Key steps:
```bash
# Apply secrets
kubectl create secret generic ai-service-secrets --from-literal=...

# Apply deployments and services
kubectl apply -f k8s/db/
kubectl apply -f k8s/service/
```

## Environment Variables

| Variable | Description | Default/Example |
|----------|-------------|-----------------|
| `DB_URL` | MySQL connection URL | `jdbc:mysql://localhost:3310/chathistoryservice` |
| `DB_USERNAME` | MySQL username | - |
| `DB_PASSWORD` | MySQL password | - |
| `REDIS_HOST` | Redis host | `localhost` |
| `REDIS_PORT` | Redis port | `6379` |
| `REDIS_PASSWORD` | Redis password | - |
| `JWT_SECRET` | Secret key for JWT validation | - |
| `GEMINI_API_KEY` | API Key for Google Gemini | - |
| `RABBIT_HOST` | RabbitMQ host | - |
| `RABBIT_PORT` | RabbitMQ port | `5672` |
| `SMTP_HOST` | SMTP server for emails | - |
| `GOOGLE_CLIENT_ID` | Google OAuth2 Client ID | - |
| `GOOGLE_CLIENT_SECRET` | Google OAuth2 Client Secret | - |

## Scripts & Useful Commands

- `mvn clean package -DskipTests`: Build the application skipping tests.
- `docker-compose up -d`: Start infrastructure services.
- `kubectl port-forward service/ai-service 8084:8084`: Access the service in K8s locally.
- `eval $(minikube docker-env)`: Point terminal to Minikube's Docker daemon.

## Project Structure

```text
├── src/main/java/com/example/project/
│   ├── AiApplication.java       # Main entry point
│   ├── cache/                   # Redis cache services
│   ├── clients/                 # Feign clients for other services
│   ├── config/                  # Configuration classes (Security, RabbitMQ, etc.)
│   ├── dto/                     # Data Transfer Objects
│   ├── entity/                  # JPA Entities
│   ├── rest/                    # REST Controllers
│   └── service/                 # Business logic (Orchestrator, Post-processing)
├── k8s/                         # Kubernetes manifests
├── Dockerfile                   # Docker build instructions
├── docker-compose.yaml          # Local infrastructure setup
└── pom.xml                      # Maven dependencies
```

## API Entry Points

- **POST** `/api/ai/process`: Processes a user message and returns an AI response.
  - Body: `{ "message": "string", "userId": "UUID" }`

## Tests

Run tests using Maven:
```bash
mvn test
```
Test files are located in `src/test/java`.

## License

TODO: Add license information.
