package com.googlecode.dex2jar.ir.test;

import com.googlecode.dex2jar.ir.ts.ConstructorGenerator;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class ConstructorGeneratorTest {

    @Test
    public void newInstanceIsEmpty() {
        ConstructorGenerator cg = new ConstructorGenerator();
        assertTrue(cg.isEmpty());
        assertNull(cg.getCurrentParentClass());
    }

    @Test
    public void addRecordsConstructorAndOwner() {
        ConstructorGenerator cg = new ConstructorGenerator();
        cg.add("LSub;", new String[]{"I"}, "LBase;");
        assertFalse(cg.isEmpty());

        Map<ConstructorGenerator.ConstructorPair, String> found = new HashMap<>();
        for (Map.Entry<ConstructorGenerator.ConstructorPair, String> e : cg.entries()) {
            found.put(e.getKey(), e.getValue());
        }
        assertEquals(1, found.size());
        ConstructorGenerator.ConstructorPair pair = found.keySet().iterator().next();
        assertEquals("LSub;", pair.getOwner());
        assertArrayEquals(new String[]{"I"}, pair.getParameterTypes());
        assertEquals("LBase;", found.get(pair));
    }

    @Test
    public void addSameOwnerAndParamsWithSameBaseIsIdempotent() {
        ConstructorGenerator cg = new ConstructorGenerator();
        cg.add("LSub;", new String[]{"I"}, "LBase;");
        cg.add("LSub;", new String[]{"I"}, "LBase;");

        int count = 0;
        for (Map.Entry<ConstructorGenerator.ConstructorPair, String> ignored : cg.entries()) {
            count++;
        }
        assertEquals(1, count);
    }

    @Test
    public void addSameOwnerAndParamsWithDifferentBaseThrows() {
        ConstructorGenerator cg = new ConstructorGenerator();
        cg.add("LSub;", new String[]{"I"}, "LBase;");

        ConstructorGenerator.ConstructorMismatchException ex = assertThrows(
                ConstructorGenerator.ConstructorMismatchException.class,
                () -> cg.add("LSub;", new String[]{"I"}, "LOtherBase;"));
        assertEquals("LBase;", ex.getOldBase());
        assertEquals("LOtherBase;", ex.getNewBase());
    }

    @Test
    public void differentParameterTypesAreDistinctEntries() {
        ConstructorGenerator cg = new ConstructorGenerator();
        cg.add("LSub;", new String[]{"I"}, "LBase;");
        cg.add("LSub;", new String[]{"J"}, "LBase;");

        int count = 0;
        for (Map.Entry<ConstructorGenerator.ConstructorPair, String> ignored : cg.entries()) {
            count++;
        }
        assertEquals(2, count);
    }

    @Test
    public void enterAndLeaveClassTracksCurrentParent() {
        ConstructorGenerator cg = new ConstructorGenerator();
        cg.enterClass("LSub;", "LBase;");
        assertEquals("LBase;", cg.getCurrentParentClass());
        cg.leaveClass();
        assertNull(cg.getCurrentParentClass());
    }

    @Test
    public void enterClassWithoutLeaveThrows() {
        ConstructorGenerator cg = new ConstructorGenerator();
        cg.enterClass("LSub;", "LBase;");
        assertThrows(IllegalStateException.class, () -> cg.enterClass("LOther;", "LOtherBase;"));
    }

    @Test
    public void constructorPairEqualsAndHashCode() {
        ConstructorGenerator.ConstructorPair a = new ConstructorGenerator.ConstructorPair("LA;",
                new String[]{"I", "Ljava/lang/String;"});
        ConstructorGenerator.ConstructorPair b = new ConstructorGenerator.ConstructorPair("LA;",
                new String[]{"I", "Ljava/lang/String;"});
        ConstructorGenerator.ConstructorPair c = new ConstructorGenerator.ConstructorPair("LA;",
                new String[]{"I"});

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
        assertNotEquals(a, null);
        assertNotEquals(a, "LA;");
    }

}
