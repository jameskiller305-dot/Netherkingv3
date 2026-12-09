import javax.tools.*;
import com.sun.source.util.JavacTask;
import java.io.File;
import java.util.*;
public class ParseOnly {
    public static void main(String[] a) throws Exception {
        JavaCompiler c = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> d = new DiagnosticCollector<>();
        StandardJavaFileManager fm = c.getStandardFileManager(d, null, null);
        List<File> files = new ArrayList<>();
        for (String s : a) files.add(new File(s));
        JavacTask t = (JavacTask) c.getTask(null, fm, d, List.of("-proc:none"), null, fm.getJavaFileObjectsFromFiles(files));
        t.parse();
        int n = 0;
        for (Diagnostic<? extends JavaFileObject> x : d.getDiagnostics()) { if (x.getKind() == Diagnostic.Kind.ERROR) { n++; System.out.println(x.getSource().getName() + ":" + x.getLineNumber() + ": " + x.getMessage(null)); } }
        System.out.println("syntax errors: " + n);
    }
}
