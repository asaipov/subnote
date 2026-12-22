import java.nio.file.*;
import java.util.*;
import java.sql.*;
import java.util.concurrent.*;
import javax.swing.*;
public class EdtAudit{
 public static void main(String[] args)throws Exception{
  var db=new Deck(Files.createTempDirectory("review-ui-").resolve("lock.sqlite"));
  var c=new Study.Card("word","значение","example","пример","desk");
  db.save(c,Deck.Target.LOCAL,(a,b)->{throw new AssertionError();});
  var holder=new java.util.concurrent.atomic.AtomicReference<Review>();
  SwingUtilities.invokeAndWait(()->holder.set(new Review(db,"desk")));
  try(var conn=DriverManager.getConnection("jdbc:sqlite:"+db.file);var st=conn.createStatement()){
   for(int delay:new int[]{0,250,750,0}){
    var gate=new CountDownLatch(1);
    st.execute("BEGIN EXCLUSIVE");
    var heartbeat=new CompletableFuture<Long>();
    SwingUtilities.invokeLater(()->{
      long start=System.nanoTime();gate.countDown();
      SwingUtilities.invokeLater(()->heartbeat.complete(System.nanoTime()-start));
      holder.get().study();
    });
    gate.await(2,TimeUnit.SECONDS);Thread.sleep(delay);st.execute("ROLLBACK");
    System.out.printf(Locale.ROOT,"%d\t%.2f%n",delay,heartbeat.get(5000,TimeUnit.MILLISECONDS)/1e6);
   }
  }
  SwingUtilities.invokeAndWait(()->holder.get().close());
 }
}
