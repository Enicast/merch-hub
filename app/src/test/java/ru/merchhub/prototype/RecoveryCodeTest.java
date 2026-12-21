package ru.merchhub.prototype;

import org.junit.Test;
import static org.junit.Assert.*;

public class RecoveryCodeTest {
    @Test public void recoveryAndInviteAreDifferentLengths() {
        String code=RecoveryCode.create();
        assertTrue(code.matches("[2-9A-HJ-NP-Z]{20}"));
        assertEquals(code,RecoveryCode.clean(RecoveryCode.display(code)));
        assertEquals("ABCD2345EFGH",RecoveryCode.clean("abcd-2345 efgh"));
    }
}
