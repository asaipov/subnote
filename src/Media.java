import java.util.concurrent.*;

final class Media {
    private Media(){}
    static final boolean WINDOWS=System.getProperty("os.name").startsWith("Windows"), MAC=System.getProperty("os.name").startsWith("Mac");
    static final ExecutorService work=Executors.newCachedThreadPool(r->{Thread t=new Thread(r,"Subnote");t.setDaemon(true);return t;});
}
