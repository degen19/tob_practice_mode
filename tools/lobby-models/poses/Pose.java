import dev.openrune.OsrsCacheProvider;
import dev.openrune.definition.codec.ModelCodec;
import dev.openrune.filesystem.Cache;
import io.netty.buffer.*;
import java.nio.file.*;
import java.util.*;

/** Dumps cache models posed at one frame of a sequence, as JSON, for tools/lobby-models/poses.py. */
public class Pose {
  static Cache cache; static OsrsCacheProvider p;
  static int[] SIN = new int[2048], COS = new int[2048];
  static { for (int i = 0; i < 2048; i++) { SIN[i] = (int)(65536.0 * Math.sin(i * 0.0030679615)); COS[i] = (int)(65536.0 * Math.cos(i * 0.0030679615)); } }
  static Map<Integer,int[][]> maps = new HashMap<>(); static Map<Integer,int[]> mapTypes = new HashMap<>();
  static void loadMap(int id) {
    if (maps.containsKey(id)) return;
    byte[] b = cache.data(1, id, 0, null); ByteBuf in = Unpooled.wrappedBuffer(b);
    int n = in.readUnsignedByte(); int[] t = new int[n]; int[][] m = new int[n][];
    for (int i = 0; i < n; i++) t[i] = in.readUnsignedByte();
    for (int i = 0; i < n; i++) m[i] = new int[in.readUnsignedByte()];
    for (int i = 0; i < n; i++) for (int j = 0; j < m[i].length; j++) m[i][j] = in.readUnsignedByte();
    maps.put(id, m); mapTypes.put(id, t);
  }
  static int smart(ByteBuf b) { int v = b.getUnsignedByte(b.readerIndex()); return v < 128 ? b.readUnsignedByte() - 64 : b.readUnsignedShort() - 0xC000; }
  record Frame(int map, int[] idx, int[] dx, int[] dy, int[] dz) {}
  static Frame frame(int fid) {
    byte[] b = cache.data(0, fid >>> 16, fid & 0xffff, null);
    if (b == null) return null;
    ByteBuf h = Unpooled.wrappedBuffer(b); int map = h.readUnsignedShort(); int len = h.readUnsignedByte();
    loadMap(map); int[] types = mapTypes.get(map);
    ByteBuf v = Unpooled.wrappedBuffer(b); v.readerIndex(3 + len);
    List<int[]> out = new ArrayList<>(); int last = -1;
    for (int i = 0; i < len; i++) {
      int attr = h.readUnsignedByte(); if (attr <= 0) continue;
      if (types[i] != 0) for (int j = i - 1; j > last; j--) if (types[j] == 0) { out.add(new int[]{j,0,0,0}); break; }
      int def = types[i] == 3 ? 128 : 0;
      int x = (attr & 1) != 0 ? smart(v) : def, y = (attr & 2) != 0 ? smart(v) : def, z = (attr & 4) != 0 ? smart(v) : def;
      out.add(new int[]{i,x,y,z}); last = i;
    }
    int n = out.size(); int[] a=new int[n],bx=new int[n],by=new int[n],bz=new int[n];
    for (int i=0;i<n;i++){a[i]=out.get(i)[0];bx[i]=out.get(i)[1];by[i]=out.get(i)[2];bz[i]=out.get(i)[3];}
    return new Frame(map,a,bx,by,bz);
  }
  public static void main(String[] args) throws Exception {
    cache = Cache.Companion.load(Path.of(System.getProperty("cache", ".data/cache/LIVE")));
    p = new OsrsCacheProvider(cache, 240); p.init();
    if (args[0].equals("seqs")) {
      StringBuilder out = new StringBuilder("{");
      for (int i = 2; i < args.length; i++) {
        if (i > 2) out.append(',');
        if (args[i].startsWith("npc:")) {
          out.append('"').append(args[i]).append("\":").append(p.getNpcs().get(Integer.parseInt(args[i].substring(4))).getModels());
          continue;
        }
        var q = p.getAnims().get(Integer.parseInt(args[i]));
        out.append('"').append(args[i]).append("\":{\"frames\":").append(q.getFrameIDs()).append(",\"delays\":").append(q.getFrameDelays()).append('}');
      }
      Files.writeString(Path.of(args[1]), out.append('}'));
      return;
    }
    if (args[0].equals("list")) {
      var n = p.getNpcs().get(Integer.parseInt(args[1])); var st = p.getAnims().get(n.getStandAnim());
      int map = frame(st.getFrameIDs().get(0)).map();
      for (var e : p.getAnims().entrySet()) { var s = e.getValue(); if (s.getFrameIDs()==null||s.getFrameIDs().isEmpty()) continue;
        try { Frame f = frame(s.getFrameIDs().get(0)); if (f != null && f.map()==map) System.out.println(e.getKey()+" frames="+s.getFrameIDs().size()); } catch (Exception ex) {} }
      return;
    }
    StringBuilder out = new StringBuilder("{"); boolean first = true;
    for (int ai = 2; ai < args.length; ai++) {
      String[] kv = args[ai].split(":"); String key = args[ai];
      int id = Integer.parseInt(kv[1]); int seq = kv.length > 2 ? Integer.parseInt(kv[2]) : -2; int fi = kv.length > 3 ? Integer.parseInt(kv[3]) : 0;
      List<Integer> models; List<Integer> from = List.of(), to = List.of(); double sx=1, sy=1, sz=1;
      if (kv[0].equals("npc")) { var n = p.getNpcs().get(id); models = n.getModels(); if (seq == -2) seq = n.getStandAnim();
        if (n.getOriginalColours()!=null){from=n.getOriginalColours();to=n.getModifiedColours();} sx=sz=n.getWidthScale()/128.0; sy=n.getHeightScale()/128.0; }
      else { var o = p.getObjects().get(id); models = o.getObjectModels(); if (seq == -2) seq = -1;
        if (o.getOriginalColours()!=null){from=o.getOriginalColours();to=o.getModifiedColours();} sx=o.getModelSizeX()/128.0; sy=o.getModelSizeY()/128.0; sz=o.getModelSizeZ()/128.0; }
      List<int[]> V = new ArrayList<>(); List<Integer> vs = new ArrayList<>(); List<int[]> F = new ArrayList<>(); List<Integer> fs = new ArrayList<>();
      for (int mid : models) {
        var m = new ModelCodec(mid, List.of()).read(Unpooled.wrappedBuffer(cache.data(7, mid, 0, null)));
        int base = V.size();
        for (int i = 0; i < m.getVertexCount(); i++) { V.add(new int[]{m.getVertexPositionsX()[i], m.getVertexPositionsY()[i], m.getVertexPositionsZ()[i]}); vs.add(m.getVertexSkins()==null?0:m.getVertexSkins()[i]); }
        int[] al = m.getTriangleAlphas(); int[] ts = m.getTriangleSkins(); int[] rt = m.getTriangleRenderTypes();
        for (int i = 0; i < m.getTriangleCount(); i++) {
          int c = m.getTriangleColors()[i] & 0xffff; int k = from.indexOf(c); if (k >= 0) c = to.get(k) & 0xffff;
          int[] pr = m.getTriangleRenderPriorities(); F.add(new int[]{base+m.getTriangleVertex1()[i], base+m.getTriangleVertex2()[i], base+m.getTriangleVertex3()[i], c, al==null?0:al[i]&0xff, pr==null?m.getRenderPriority():pr[i], rt==null?0:rt[i]});
          fs.add(ts==null?0:ts[i]);
        }
      }
      if (seq >= 0) {
        var s = p.getAnims().get(seq); int fid = s.getFrameIDs().get(Math.min(fi, s.getFrameIDs().size()-1));
        Frame f = frame(fid); int[][] lab = maps.get(f.map()); int[] types = mapTypes.get(f.map());
        Map<Integer,List<Integer>> vg = new HashMap<>(), fg = new HashMap<>();
        for (int i=0;i<vs.size();i++) vg.computeIfAbsent(vs.get(i),x->new ArrayList<>()).add(i);
        for (int i=0;i<fs.size();i++) fg.computeIfAbsent(fs.get(i),x->new ArrayList<>()).add(i);
        int ox=0, oy=0, oz=0;
        for (int t=0;t<f.idx().length;t++) {
          int ti=f.idx()[t]; int type=types[ti]; int[] ls=lab[ti]; int dx=f.dx()[t], dy=f.dy()[t], dz=f.dz()[t];
          if (type==0) { int cnt=0; ox=oy=oz=0; for (int l:ls) for (int v: vg.getOrDefault(l,List.of())) { ox+=V.get(v)[0]; oy+=V.get(v)[1]; oz+=V.get(v)[2]; cnt++; }
            if (cnt>0){ox=ox/cnt+dx;oy=oy/cnt+dy;oz=oz/cnt+dz;} else {ox=dx;oy=dy;oz=dz;} }
          else if (type==1) { for (int l:ls) for (int v: vg.getOrDefault(l,List.of())) { V.get(v)[0]+=dx; V.get(v)[1]+=dy; V.get(v)[2]+=dz; } }
          else if (type==2) { int ax=(dx&255)*8, ay=(dy&255)*8, az=(dz&255)*8;
            for (int l:ls) for (int v: vg.getOrDefault(l,List.of())) { int[] q=V.get(v); int x=q[0]-ox, y=q[1]-oy, z=q[2]-oz;
              if (az!=0){int sn=SIN[az],cs=COS[az]; int nx=y*sn+x*cs>>16; y=y*cs-x*sn>>16; x=nx;}
              if (ax!=0){int sn=SIN[ax],cs=COS[ax]; int ny=y*cs-z*sn>>16; z=y*sn+z*cs>>16; y=ny;}
              if (ay!=0){int sn=SIN[ay],cs=COS[ay]; int nx=z*sn+x*cs>>16; z=z*cs-x*sn>>16; x=nx;}
              q[0]=x+ox; q[1]=y+oy; q[2]=z+oz; } }
          else if (type==3) { for (int l:ls) for (int v: vg.getOrDefault(l,List.of())) { int[] q=V.get(v); q[0]=(q[0]-ox)*dx/128+ox; q[1]=(q[1]-oy)*dy/128+oy; q[2]=(q[2]-oz)*dz/128+oz; } }
          else if (type==5) { for (int l:ls) for (int fi2: fg.getOrDefault(l,List.of())) { int[] q=F.get(fi2); q[4]=Math.max(0,Math.min(255,q[4]+dx*8)); } }
        }
      }
      StringBuilder v=new StringBuilder(), fsb=new StringBuilder();
      for (int[] q:V){ if(v.length()>0)v.append(','); v.append('[').append((int)(q[0]*sx)).append(',').append((int)(q[1]*sy)).append(',').append((int)(q[2]*sz)).append(']'); }
      int fiX=0; for (int[] q:F){ int ix=fiX++; if(fsb.length()>0)fsb.append(','); fsb.append('[').append(q[0]).append(',').append(q[1]).append(',').append(q[2]).append(',').append(q[3]).append(',').append(q[4]).append(',').append(ix).append(',').append(q[5]).append(',').append(q[6]).append(']'); }
      if(!first) out.append(','); first=false;
      out.append('"').append(key).append("\":{\"v\":[").append(v).append("],\"f\":[").append(fsb).append("],\"vs\":").append(vs).append(",\"fs\":").append(fs).append("}");
    }
    out.append('}'); Files.writeString(Path.of(args[1]), out);
  }
}
