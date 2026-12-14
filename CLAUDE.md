# Development Guidelines

## Tech Stack
- Java 25
- Spring Boot 4.x
- Temporal - latest

## Coding Standards
- Follow SOLID principles.
- Follow clean code practices.
- Use constructor injection instead of field injection.
- Prefer meaningful variable and method names.
- Avoid unnecessary code duplication.
- Keep methods small and focused.

## Architecture
- Follow a layered architecture.
- Keep controllers thin.
- Business logic belongs in service classes.
- Repository classes should handle database access.
- Use DTOs for API request and response objects.

## Testing
- Write unit tests for business logic.
- Use JUnit 5 and Mockito.
- Add integration tests for critical APIs.
- Ensure existing tests pass before completing changes.

## Development Rules
- Don't introduce new dependencies without justification.
- Don't modify unrelated files.
- Explain significant architectural decisions.
- Never assume requirements; ask when something is unclear.