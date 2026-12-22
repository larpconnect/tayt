---
name: tayt-iosp
description: Apply, refactor, and review Java code using the Integration Operation Segregation Principle (IOSP) on modern Java (Java 21-25+). Use whenever writing, designing, refactoring, or reviewing Java classes and methods for IOSP compliance, separating orchestration (Integrations) from business logic and I/O (Operations), removing mixed logic-and-wiring methods, replacing if/else, loops, or try/catch in orchestrators with continuations or sealed result types, designing mock-free unit tests, or configuring ArchUnit and cyclomatic complexity checks for IOSP.
---

# Tayt IOSP

Enforce the Integration Operation Segregation Principle (IOSP) in modern Java so every method does exactly one thing: either compute/perform work (Operation) or compose other methods (Integration), never both. This separation produces shallow, readable call graphs, mock-free unit tests for business logic, and predictable refactoring boundaries.

## When to Use

- Designing or implementing new Java services, use cases, or domain workflows with strict separation of orchestration and logic.
- Refactoring long or tangled Java methods that mix control flow, calculations, database/HTTP calls, and collaborator orchestration.
- Reviewing human-written or AI-generated Java code for IOSP compliance and testability.
- Setting up static checks (Checkstyle, PMD, ArchUnit) to keep Integrations free of logic and Operations free of orchestration.

## Core Rule

Classify every non-trivial method into exactly one of two categories:

- **Operation:** Contains logic (branches, loops, calculations, stream transformations, exception handling) OR direct external/library I/O (JDBC, HTTP, filesystem, clock, broker). Never calls other application methods in the same functional layer; only calls JDK/library APIs, record constructors, and plain data accessors.
- **Integration:** Contains only orchestration (calling Operations and other Integrations to wire data and control flow). Contains zero logic: no `if`, `else`, `switch`, loops, ternary operators, boolean logic, arithmetic, `try/catch`, or stream filtering. Target **Cyclomatic Complexity = 1**.

## Steps

### 1. Split Operations into Pure Logic vs. Thin I/O Adapters

Never combine domain rules with infrastructure calls inside the same Operation. Keeping them separate ensures domain logic tests require zero mocks and zero containers.

- **Pure Logic Operations:** Deterministic functions operating on immutable inputs (Java `record`s, primitives, value objects). Own all validation, scoring, mapping, filtering, and branching decisions.
- **Thin I/O Operations:** Single-purpose adapters wrapping external systems (repositories, HTTP clients, queues, clocks). Catch infrastructure exceptions inside the I/O Operation and translate them into explicit domain `sealed interface` results so Integrations never need `try/catch`.

```java
public sealed interface LoadOutcome permits LoadOutcome.Found, LoadOutcome.NotFound, LoadOutcome.Failed {
    record Found(Order order) implements LoadOutcome {}
    record NotFound(OrderId id) implements LoadOutcome {}
    record Failed(String reason) implements LoadOutcome {}
}

// Thin I/O Operation: translates JDBC/storage failures into a domain result
public LoadOutcome loadOrder(OrderId id) {
    try {
        return jdbcClient.sql("SELECT ... WHERE id = ?").param(id.value())
            .query(OrderRow.class).optional()
            .<LoadOutcome>map(row -> new LoadOutcome.Found(row.toDomain()))
            .orElseGet(() -> new LoadOutcome.NotFound(id));
    } catch (DataAccessException ex) {
        return new LoadOutcome.Failed(ex.getMessage());
    }
}
```

### 2. Keep Integrations Purely Compositional (CC = 1)

Write Integrations as linear pipelines or continuation-passing compositions. Because an Integration has no branches, it reads like a table of contents for a workflow.

- Pass functional continuations (`Consumer`, `Function`, `Runnable`) into a dedicated **decision Operation** when a workflow must branch.
- Avoid deeply nested callback pyramids by extracting each continuation target into a named Integration or Operation method reference (`this::stepName`).
- For collections, put iteration and filtering inside an Operation (or a dedicated higher-order traversal Operation that accepts a per-item handler) rather than placing `for`, `while`, or `.stream().filter(...)` directly in an Integration.

```java
// Pure Logic Operation: owns the branching rule and is unit-tested with zero mocks
public void dispatchLoadOutcome(
    LoadOutcome outcome,
    Consumer<Order> onFound,
    Consumer<OrderId> onNotFound,
    Consumer<String> onFailed) {
    switch (outcome) {
        case LoadOutcome.Found(var order) -> onFound.accept(order);
        case LoadOutcome.NotFound(var id) -> onNotFound.accept(id);
        case LoadOutcome.Failed(var reason) -> onFailed.accept(reason);
    }
}

// Integration: Cyclomatic Complexity = 1, zero logic, pure composition
public void processOrder(OrderId id) {
    LoadOutcome outcome = orderStore.loadOrder(id);
    orderRouter.dispatchLoadOutcome(
        outcome,
        this::fulfillOrder,
        auditLog::recordMissingOrder,
        alertPort::notifyStorageFailure);
}
```

### 3. Refactor Mixed Methods Top-Down

When converting existing code to IOSP, work in four small passes rather than rewriting blindly:

1. Mark every line in the target method as **Logic**, **I/O**, or **Orchestration**.
2. Extract cohesive **Pure Logic Operations** first (calculations, validations, mapping, branching predicates) and cover them with fast unit tests.
3. Extract **Thin I/O Operations** for every database, network, clock, or filesystem call, converting checked/infrastructure exceptions into sealed result types.
4. Rewrite the original method as an **Integration** that only invokes the extracted Operations and child Integrations, confirming its Cyclomatic Complexity is `1`.

### 4. Align Tests to the IOSP Boundary

IOSP eliminates mock-heavy unit tests because each method type has one natural test level:

- **Pure Logic Operations:** Test directly with plain JUnit unit tests and concrete inputs. Use zero mocking frameworks.
- **Thin I/O Operations:** Test with narrow integration tests against real engines (e.g., Testcontainers for PostgreSQL, WireMock for HTTP) to verify SQL, serialization, and error translation.
- **Integrations:** Verify with high-level component or end-to-end behavioral tests (or lightweight in-memory fakes for external ports) checking observable outcomes rather than asserting mock call counts.

## Verification Checklist

Check these criteria before approving an IOSP implementation or refactor:

- Every Integration method has Cyclomatic Complexity = 1 (zero `if`, `switch`, loops, `?:`, `&&`, `||`, or `try/catch`).
- Every Pure Logic Operation compiles and passes JUnit tests with zero mocks and zero Spring or I/O dependencies.
- Every I/O Operation performs one focused external interaction and never embeds domain business rules.
- No method both calls another application workflow method AND performs conditional logic or data transformation.
- All records, constructors, and simple getters remain inline where they represent plain data access rather than over-abstracted micro-methods.

## Gotchas

- **Smuggling logic inside lambdas or streams:** Writing `items.stream().filter(x -> x.active()).map(this::handle).toList()` inside an Integration violates IOSP because filtering and iteration are logic. Move the filtering into a Pure Logic Operation and pass the filtered result forward.
- **Treating `Optional.ifPresentOrElse` or `orElseThrow` as logic-free:** Hidden branching inside `Optional` chains in an Integration is still branching logic. Move optional unpacking and decision routing into a Logic Operation.
- **Over-fragmenting data access:** Calling `record` constructors, getters, or `List.copyOf` is plain data handling, not a violation of Operation leaf purity. Do not create wrapper methods for trivial value construction.
- **Mixing Logic and I/O in one "Operation":** A method that queries PostgreSQL AND calculates a discount is two Operations glued together, making the discount untestable without a database. Split the query (I/O Operation) from the calculation (Pure Logic Operation) and wire them in an Integration.
- **Callback pyramids in Java:** Nesting three or more continuation lambdas inline makes Integrations hard to read. Always extract named private or package-private Integration methods and pass method references (`this::nextStep`), or group sequential pure checks into one Pure Logic Operation returning a sealed result.
- **Mocking every Operation in Integration tests:** If you mock five Operations to assert their exact invocation order, tests become brittle to refactoring. Prefer behavioral tests over real Pure Logic Operations plus thin in-memory fakes or real test containers for I/O boundaries.
