# EASy-Producer scenario tests

## Running in Eclipse

Run `net.ssehub.easy.producer.scenario_tests.AllTests` to include the scenario setup
before `RealTests`. In **Run → Run Configurations**, select the JUnit launch for
this suite. On the **Arguments** tab, add the following line under **VM arguments**
and click **Apply**.

```text
--add-opens=java.xml/com.sun.org.apache.xerces.internal.dom=ALL-UNNAMED
```

Keep this setting local to the test launch. The Maven/Tycho test configuration
already supplies it.

## XML attribute order

The scenario tests compare generated XML as text. `XmlElement.synchronizeAttributeSequence()`
uses reflective access to the JDK's Xerces DOM to preserve the attribute order
from the template. Without the VM argument, the console can report
`Cannot change sequence of XML attributes` followed by a module access error.
For example, the generated `build-jk.xml` can start with `basedir`, `default`,
`name` where the template specifies `name`, `default`, `basedir`.

If this happens in `testIipEcosphereOct21`, `testIipEcosphereNov21`,
`testIipEcosphereSep22`, or `testOktoflowJun24`, check the VM arguments on the
launch that ran the tests. Keep the expected XML files unchanged.
