## Login UI

### The login view is overridden from `src/main/resources/templates`
`ThymeleafOverrideConfiguration` registers a highest-priority resolver (order −1) that serves
`login/casLoginView` from the classpath copy under `src/main/resources/templates/`, ahead of the
overlaid CAS WAR. That copy is the source of truth (team decision); the diverging copy in
`src/main/webapp/WEB-INF/templates/login/` is stale and must not be edited. To override another
view, add its name to `OVERRIDDEN` and its file under `src/main/resources/templates/`.
Evidence: ThymeleafOverrideConfiguration.java (`OVERRIDDEN`, `getOrder`), both casLoginView.html copies differ.

✅ Good:
```java
    private static final Set<String> OVERRIDDEN = Set.of("login/casLoginView");
```

### Branding is markup in the template plus `custom.css`, not injected HTML
Product branding (title "Kompas", subtitle, helper text) is written directly in
`casLoginView.html`; styling and hiding of stock CAS chrome (header, drawer, footer, sidebars) is in
`static/css/custom.css` with `!important` overrides, linked via `th:href="@{/css/custom.css}"`.
Evidence: templates/login/casLoginView.html, static/css/custom.css ("Hide all CAS chrome" block).

✅ Good:
```html
            <div class="assistance-branding">
                <p class="assistance-title">Kompas</p>
                <p class="assistance-subtitle">aplikacja kierowcy</p>
```

### UI strings are Polish, overridden in `messages.properties`
CAS message keys (`screen.welcome.*`, `cas.login.pagetitle`) are overridden in
`src/main/resources/messages.properties` with Polish text.
Evidence: messages.properties (6 keys).

✅ Good:
```properties
screen.welcome.label.netid=Uzytkownik
```

### UNKNOWN — confirm with the team: Polish diacritics in messages
`messages.properties` writes Polish without diacritics (`Uzytkownik`, `Haslo`) while the template
uses them (`Zaloguj się`); unclear whether that is deliberate (encoding) or an oversight.
