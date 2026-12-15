## Minimal implementation

### Delete unwired code instead of keeping it "for later"
`LoginPageCustomizationAutoConfiguration` (an HTML-rewriting filter for the login page) is not in
the auto-configuration imports, so it never runs, and its branding contradicts the live template.
Team decision: it is dead code — login branding lives in the Thymeleaf template. Don't extend it
or copy its approach; remove it when touching that area.
Evidence: LoginPageCustomizationAutoConfiguration.java; absent from META-INF/spring/...AutoConfiguration.imports.

❌ Avoid:
```java
    private static final String BRANDING =
        "<div class=\"assistance-branding\">" +
```

### Build only what is called
_baseline default — not yet confirmed against this repo_
Create only methods and classes with an actual caller; no stubs or interfaces "for future extensibility".

### No speculative abstractions
_baseline default — not yet confirmed against this repo_
Skip factories, strategies and adapters unless there is an immediate second use.
