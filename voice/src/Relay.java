package friends.voice;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.channel.group.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.*;
import io.netty.handler.codec.http.websocketx.*;
import io.netty.handler.timeout.ReadTimeoutHandler;
import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.concurrent.TimeUnit;

final class Relay implements AutoCloseable {
    private final Map<String,byte[]> files=new HashMap<>();
    private final URI origin;
    private final Room room;
    private final EventLoopGroup group;
    private final EventLoop loop;
    private final ChannelGroup clients;
    private Channel server;
    Relay(URI origin,int radius) throws IOException {
        this.origin=origin;
        for(String file:List.of("index.html","app.js","audio.js","style.css")){
            try(InputStream in=getClass().getResourceAsStream("/web/"+file)){
                files.put(file.equals("index.html")?"/":"/"+file, Objects.requireNonNull(in).readAllBytes());
            }
        }
        room=new Room(radius,()->System.nanoTime()/1_000_000);
        group=new NioEventLoopGroup(1);
        loop=group.next();
        clients=new DefaultChannelGroup(loop);
    }
    static boolean validOrigin(URI u) {
        return "https".equals(u.getScheme()) && u.getHost()!=null &&
            u.getRawUserInfo()==null && u.getPort()<=65535 && u.getPort()!=0 &&
            u.toString().equals("https://"+u.getRawAuthority());
    }
    record Route(String local,String peer) {
        Route {
            if(!privateAddress(local)||!privateAddress(peer)||
                local.equals("127.0.0.1")!=peer.equals("127.0.0.1"))
                throw new IllegalArgumentException("Use loopback or a private IPv4 pair");
        }
        private static boolean privateAddress(String ip){
            if("127.0.0.1".equals(ip))return true;
            if(ip==null||!io.netty.util.NetUtil.isValidIpV4Address(ip))return false;
            try{
                var addr=java.net.InetAddress.getByName(ip);
                return addr.getHostAddress().equals(ip)&&addr.isSiteLocalAddress();
            }catch(java.net.UnknownHostException ex){return false;}
        }
        boolean loopback(){return "127.0.0.1".equals(local);}
        boolean accepts(String remote){return peer.equals(remote);}
    }
    void bind(int port,Route route){
        server=new ServerBootstrap().group(group).channel(NioServerSocketChannel.class)
            .childOption(ChannelOption.TCP_NODELAY,true)
            .childOption(ChannelOption.WRITE_BUFFER_WATER_MARK,new WriteBufferWaterMark(4096,8192))
            .childHandler(new ChannelInitializer<SocketChannel>(){
                @Override protected void initChannel(SocketChannel ch){
                    // Trust only the TCP peer, never a client-supplied forwarding header.
                    if(!route.accepts(ch.remoteAddress().getAddress().getHostAddress())){
                        ch.close();
                        return;
                    }
                    clients.add(ch);
                    ch.pipeline().addLast(new ReadTimeoutHandler(15),new HttpServerCodec(),
                        new HttpObjectAggregator(2048),new Page(),
                        new WebSocketServerProtocolHandler("/ws",null,false,1024),new Client());
                }
            }).bind(route.local,port).syncUninterruptibly().channel();
    }
    void snapshot(Map<UUID,Room.PlayerInfo> players){loop.execute(()->room.snapshot(players));}
    void issue(UUID player,String code){loop.execute(()->room.issue(player,code));}
    void leave(UUID player){loop.execute(()->room.leave(player));}
    @Override public void close(){
        if(server!=null)server.close().awaitUninterruptibly();
        loop.submit(room::shutdown).awaitUninterruptibly();
        clients.close().awaitUninterruptibly();
        group.shutdownGracefully(0,2,TimeUnit.SECONDS).awaitUninterruptibly();
    }
    private final class Page extends SimpleChannelInboundHandler<FullHttpRequest>{
        @Override protected void channelRead0(ChannelHandlerContext ctx,FullHttpRequest req){
            boolean head=HttpMethod.HEAD.equals(req.method());
            if(!req.decoderResult().isSuccess()||(!head&&!HttpMethod.GET.equals(req.method()))||
                    !origin.getRawAuthority().equalsIgnoreCase(req.headers().get("Host"))){
                ctx.close();return;
            }
            if(!head && "/ws".equals(req.uri()) && origin.toString().equals(req.headers().get("Origin")) &&
                    "websocket".equalsIgnoreCase(req.headers().get("Upgrade"))){
                ctx.fireChannelRead(req.retain());return;
            }
            byte[] data=files.get(req.uri());
            if(data==null){ctx.close();return;}
            String type=req.uri().endsWith(".js")?"text/javascript":req.uri().endsWith(".css")?"text/css":"text/html";
            var res=new DefaultFullHttpResponse(HttpVersion.HTTP_1_1,HttpResponseStatus.OK,
                head?Unpooled.EMPTY_BUFFER:Unpooled.wrappedBuffer(data));
            res.headers().set("Content-Type",type+"; charset=utf-8").setInt("Content-Length",data.length)
                .set("Cache-Control","no-store").set("Referrer-Policy","no-referrer")
                .set("Permissions-Policy","microphone=(self), camera=(), display-capture=()")
                .set("X-Content-Type-Options","nosniff")
                .set("Content-Security-Policy","default-src 'none'; style-src 'self'; script-src 'self'; worker-src 'self'; "+
                    "frame-ancestors 'none'; base-uri 'none'; form-action 'none'; connect-src 'self' "+
                    (origin.getScheme().equals("https")?"wss://":"ws://")+origin.getRawAuthority());
            ctx.writeAndFlush(res).addListener(ChannelFutureListener.CLOSE);
        }
    }
    private final class Client extends SimpleChannelInboundHandler<WebSocketFrame> implements Room.Sink {
        private Channel channel;
        private Room.User user;
        private long window;
        private int frames,actions;
        @Override public void channelActive(ChannelHandlerContext ctx){
            channel=ctx.channel();
            loop.schedule(()->{if(user==null)channel.close();},10,TimeUnit.SECONDS);
            ctx.fireChannelActive();
        }
        @Override protected void channelRead0(ChannelHandlerContext ctx,WebSocketFrame frame){
            long time=System.nanoTime();
            if(time-window>=1_000_000_000L){window=time;frames=actions=0;}
            if(!frame.isFinalFragment()){close();return;}
            if(frame instanceof TextWebSocketFrame text){
                if(++actions>24||frame.content().readableBytes()>96){close();return;}
                String message=text.text();
                if(user==null){
                    user=room.connect(message,this);
                    if(user==null)close();
                }else if(message.equals("ping"))send("{\"pong\":true}");
                else if(!room.control(user,message))send("{\"denied\":true}");
            }else if(frame instanceof BinaryWebSocketFrame && user!=null){
                if(++frames>85||frame.content().readableBytes()!=Room.FRAME){close();return;}
                if(!user.mic)return;
                byte[] bytes=new byte[Room.FRAME];
                frame.content().readBytes(bytes);
                room.frame(user,bytes);
            }else close();
        }
        @Override public void send(String json){
            if(!channel.isWritable()){close();return;}
            channel.writeAndFlush(new TextWebSocketFrame(json));
        }
        @Override public void audio(int peer,byte[] frame){
            if(channel.isWritable())channel.writeAndFlush(new BinaryWebSocketFrame(
                channel.alloc().buffer(frame.length+4).writeInt(peer).writeBytes(frame)));
        }
        @Override public void close(){channel.close();}
        @Override public void channelInactive(ChannelHandlerContext ctx){room.disconnect(user);}
        @Override public void exceptionCaught(ChannelHandlerContext ctx,Throwable error){ctx.close();}
    }
}
