package dk.fido2603.mydog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DiagnosticValueTest {
    @Test
    void missingRepairValuesAreRepresentedWithoutNullMapEntries() {
        assertEquals("<eksik>", MyDog.diagnosticValue(null));
        assertEquals("42", MyDog.diagnosticValue(42));
        assertEquals("HOVER", MyDog.diagnosticValue("HOVER"));
    }
}
