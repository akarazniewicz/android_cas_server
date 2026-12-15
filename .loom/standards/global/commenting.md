## Commenting

### Comments explain why, especially in the pom
Dependencies and plugins in `pom.xml` carry a short XML comment saying why they are there
(CAS splits APIs across many small modules, so the reason is not obvious from the artifactId).
Java code is sparsely commented: only non-obvious steps get a short comment.
Evidence: pom.xml (10 explanatory comments over 12 dependencies, plus the repositories and war-plugin blocks).

✅ Good:
```xml
        <!-- JSON-file service registry (reads services/*.json from classpath) -->
```

### No changelog comments
_baseline default — not yet confirmed against this repo_
Comments are timeless explanations — never notes about recent fixes or who changed what.
