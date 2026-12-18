package test.de.uni_hildesheim.sse.vil.templatelang;

import org.junit.runner.RunWith;
import org.junit.runners.Suite;

/**
 * Test Suite, which starts all individual test cases.
 * @author El-Sharkawy
 * @author Holger Eichelberger
 */
@RunWith(Suite.class)
@Suite.SuiteClasses({BasicTests.class, ExecutionTests.class, XmlExecutionTests.class,
    VilBuildLanguageProposalProviderTest.class})
public class AllTests {

}
