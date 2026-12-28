using System.Net;
using System.Net.Sockets;
namespace RahaNetMonitor;

internal static class EtwTest {
    public static void Run(string result) {
        var root=Path.Combine(Path.GetTempPath(),"raha-test-"+Guid.NewGuid().ToString("N"));
        using var capture=new ProcessTraffic(root);
        var task=Task.Run(capture.Capture);
        try{
            for(int i=0;i<100 && !capture.Ready && !task.IsCompleted;i++)Thread.Sleep(100);
            if (!capture.Ready)throw new InvalidOperationException(capture.Status);
            int delay=int.Parse(Environment.GetEnvironmentVariable("DELAY_MS") ?? "500");
            Thread.Sleep(delay);
            using var listener=new TcpListener(IPAddress.Loopback,0);
            listener.Start();
            using var writer=new TcpClient();
            writer.Connect((IPEndPoint)listener.LocalEndpoint);
            using var reader=listener.AcceptTcpClient();
            using var udp=new UdpClient(new IPEndPoint(IPAddress.Loopback,0));
            using var send=new UdpClient();
            udp.Client.ReceiveTimeout=2000;
            byte[] block=new byte[4096];
            for(int i=0;i<50 && !task.IsCompleted;i++){
                writer.GetStream().Write(block);reader.GetStream().ReadExactly(block);
                send.Send(block,512,(IPEndPoint)udp.Client.LocalEndPoint!);
                IPEndPoint? peer=null;udp.Receive(ref peer);Thread.Sleep(100);
            }
            foreach(int ms in new[]{0,500,1500,4000,4000}) {
            Thread.Sleep(ms);
            var totals=capture.Read(DateTime.Today).Where(x=>x.Pid==Environment.ProcessId && x.Scope=="Loopback").ToList();
            var tcp=totals.Where(x=>x.Protocol=="TCP").Sum(x=>x.Tx);
            var udpBytes=totals.Where(x=>x.Protocol=="UDP").Sum(x=>x.Tx);
            File.AppendAllText(result,$"start={delay}, additional={ms} TCP={tcp} UDP={udpBytes}. {capture.Status}"+Environment.NewLine);
            if(tcp==204800 && udpBytes==25600)break;
            }
        } finally {capture.Dispose();task.Wait(3000);if(Directory.Exists(root))Directory.Delete(root,true);}
    }
}
