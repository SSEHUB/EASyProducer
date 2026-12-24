# Repository Guidelines

## Project Structure

- `Plugins/` contains the Java and Eclipse plug-ins, grouped by function. `VarModel/` defines the variability model, `IVML/` contains the modeling language tooling, and `Instantiation/` contains VIL and VTL. `Instantiators/` provides extensions.
- Plug-in Java sources live in `src/`. Sibling test plug-ins, such as `Plugins/VarModel/Model.tests/`, also use `src/` and keep model fixtures in `testdata/` where present.
- `EASy-Standalone/` contains headless distributions and the CLI. `Features/` and `Update Sites/` define Eclipse packaging. `Example_SPLs/` contains sample product lines, `doc/` contains documentation, and UI plug-ins keep graphics in `icons/`.

## Build and Local Development

- Use JDK 21, Maven 3.9.7, and Ant 1.10.3 for source builds, as documented in `README.md`.
- Run `mvn clean install` from each plug-in directory with a `pom.xml` to build and install artifacts locally. Follow the subproject order in each group's `build.xml`. Start with `Libs`, then `VarModel`, `IVML`, `Reasoner`, `Instantiation`, `Instantiators`, `Integration`, and `EASy-Producer`, all under `Plugins/`.
- When changing the build sequence, keep it in sync with the root Maven reactor `pom.xml` and with the order of the corresponding artifacts in `deploying/deployCentral.sh`.
- For Eclipse development, install Xtext 2.34, select an installed JDK, and use `launching/eclipse2024-06/EASy-Producer.launch` to start a runtime Eclipse instance.

## Coding Style

Use four spaces for Java indentation and place opening braces on the same line. Depending on the existing formatting, use a 120-character line limit for the newer code files and an 80-character line limit for the older files. Avoid mixing line length limits in the same code file. Use `UpperCamelCase` for classes, `lowerCamelCase` for methods and fields, and `UPPER_SNAKE_CASE` for constants. Configure Eclipse Checkstyle 8.35 with `Plugins/EASy-Producer/de.uni-hildesheim.sse.PLugin/EASy-Producer Checkstyle.xml` under the name `SSE Checkstyle Configuration`. Fix Checkstyle errors before committing. Create a `package-info.java` for Javadoc in new packages. When Codex modifies a Java class, add `@author ChatGPT codex` to its class Javadoc and keep existing author tags.

- Check every new or modified Java method and constructor, including tests, against the applicable Checkstyle configuration. The EASy-Producer configuration caps methods and constructors at 70 lines. The IVML-specific configuration caps them at 85 where it applies.
- Keep boolean expressions to at most four clauses. Checkstyle's `BooleanExpressionComplexity` default allows three counted boolean operators per expression. When splitting a condition, preserve evaluation order and short-circuiting.
- Run the applicable Checkstyle checks on changed Java files before handing them back. Split long methods at clear responsibilities and give complex conditions meaningful names. Avoid adding suppressions to accommodate new code.

## Testing

Use JUnit 4 in the matching test plug-in. Mirror the production package, suffix test classes with `Test`, and store IVML, VIL, or VTL fixtures alongside the suite in `testdata/`. After building dependencies, run `mvn -f Plugins/VarModel/Model.tests/pom.xml verify` for the model suite. Add regression coverage for behavior changes.

## Commits and Pull Requests

Use short, descriptive commit subjects. Recent history uses component prefixes when helpful and appends issue references where applicable, as in `secure parsing #89`. In pull requests, summarize the behavior change, link related issues, list the tests run, and include screenshots for visible Eclipse UI changes.
