import io.github.shoppingnpc.tva.loki.CaseEngine;
import io.github.shoppingnpc.tva.loki.CaseEngine.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.File;

public class EngineCheck {
    public static void main(String[] args) throws Exception {
        Script s = new ObjectMapper().readValue(new File("scenarios/case-0001.json"), Script.class);
        for (long t = 0; t < 60000; t++) {
            State end = CaseEngine.at(s, 70000, t);
            boolean success = end.status() == Status.PRUNED;
            if (success != (t < 50000) || (success && end.evidence().size()==3) != (t>36000 && t<50000))
                throw new AssertionError(t);
        }
        if (CaseEngine.at(s, 60000, null).status() != Status.BREACHED) throw new AssertionError();
        for (Long reset : new Long[]{null,0L,36000L,36001L,49999L,50000L}) {
            State end = CaseEngine.at(s, 70000, reset);
            for (long t = 0; t <= 70000; t += 250) {
                State now = CaseEngine.at(s, t, reset != null && reset <= t ? reset : null);
                if (!end.events().subList(0, now.events().size()).equals(now.events()))
                    throw new AssertionError("事件前缀不一致 " + t);
            }
        }
        System.out.println("60000 个重置时刻及逐步推进检查通过");
    }
}
