package dev.howard.colorosenhance;
import android.content.Context;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
/** Executes a fixed set of packaged scope operations. */
public final class ScopeRestarter {
    public enum Action {
        STANDARD("launcher","systemui","phone","settings"),
        ALL("engine","launcher","systemui","phone","settings"),
        SYSTEM_UI("systemui"), LAUNCHER("launcher"), NAVIGATION("launcher","systemui"), PHONE("phone"),
        AOD("engine","systemui"), SETTINGS("settings"), REBOOT("reboot");

        private final List<String> targets;
        Action(String... targets) { this.targets=List.of(targets); }
        public String menuTitle() {
            return switch(this) {
                case REBOOT -> "重启手机";
                case STANDARD -> "一键重启作用域";
                case ALL -> "重启全部作用域进程";
                default -> "重启此页作用域进程";
            };
        }
        public static List<Action> menu(String route) {
            Action page = forPage(route);
            return page == null ? List.of(REBOOT, ALL) : List.of(REBOOT, page, ALL);
        }
        public static Action forPage(String route) {
            if (SettingsLayout.SIDE_BACK.equals(route)) return SYSTEM_UI;
            String feature = route == null ? "" : SettingsLayout.group(route);
            if (feature == null) return null;
            return switch (feature) {
                case "cloud", "battery", "icons", "control_center" -> SYSTEM_UI;
                case "navigation" -> NAVIGATION;
                case "dock", "desktop_glass" -> LAUNCHER;
                case "aod" -> AOD;
                case "sim" -> PHONE;
                case "integration" -> SETTINGS;
                default -> null;
            };
        }
        public String targetSummary() {
            return String.join("、",targets.stream().map(ScopeRestarter::title).toList());
        }
        public String menuTitle(Context context) {
            return SettingsCatalog.displayLabel(context, menuTitle());
        }
        public String targetSummary(Context context) {
            return names(context, targets);
        }
        public String confirmation() {
            if(this==REBOOT) return "手机将完整重启。请先保存工作并结束通话，重启后可能需要输入 SIM PIN。\n\n首次执行需在 KernelSU 中授权 root。";
            String text = "将重启"+targetSummary()+"。";
            if (targets.contains("launcher")) text += "桌面和最近任务会短暂重新加载。";
            if (targets.contains("systemui")) text += "状态栏和锁屏会短暂重新加载。";
            if (targets.contains("phone")) text += "电话和移动网络可能暂时中断，请先结束通话。SIM PIN 开机验证需完整重启手机。";
            if (targets.contains("engine")) text += "多彩引擎由系统按需重新启动。";
            if (targets.contains("settings")) text += "系统设置将关闭后重新打开。";
            return text+"\n\n首次执行需在 KernelSU 中授权 root。系统框架作用域需要完整重启手机。";
        }
        public String confirmation(Context context) {
            if (this == REBOOT) return SettingsCatalog.displayLabel(context, confirmation());
            var details = new StringJoiner(LocalizedText.fromModule(context, R.string.scope_sentence_separator, ""));
            details.add(LocalizedText.fromModule(context, R.string.scope_restart_confirmation, "将重启%1$s。", targetSummary(context)));
            if (targets.contains("launcher")) details.add(SettingsCatalog.displayLabel(context, "桌面和最近任务会短暂重新加载。"));
            if (targets.contains("systemui")) details.add(SettingsCatalog.displayLabel(context, "状态栏和锁屏会短暂重新加载。"));
            if (targets.contains("phone")) details.add(SettingsCatalog.displayLabel(context, "电话和移动网络可能暂时中断，请先结束通话。SIM PIN 开机验证需完整重启手机。"));
            if (targets.contains("engine")) details.add(SettingsCatalog.displayLabel(context, "多彩引擎由系统按需重新启动。"));
            if (targets.contains("settings")) details.add(SettingsCatalog.displayLabel(context, "系统设置将关闭后重新打开。"));
            return details + SettingsCatalog.displayLabel(context, "\n\n首次执行需在 KernelSU 中授权 root。系统框架作用域需要完整重启手机。");
        }
    }
    public enum Code { SUCCESS, ROOT_UNAVAILABLE, ROOT_DENIED, TARGET_UNAVAILABLE, FAILED, TIMEOUT }
    public record Outcome(Code code,String target,List<String> completed) {
        public Outcome { completed=List.copyOf(completed); }
        public String message() {
            if(code==Code.SUCCESS) {
                if (completed.equals(List.of("reboot"))) return "已请求重启手机。";
                if (completed.equals(Action.STANDARD.targets))
                    return Action.STANDARD.targetSummary()+"已重启。SIM PIN 开机验证仍需完整重启手机。";
                return "已处理"+String.join("、",completed.stream().map(ScopeRestarter::title).toList())+"。"
                        +(completed.contains("engine") ? "多彩引擎由系统按需启动。" : "");
            }
            String prefix=completed.isEmpty()?"":"已完成："+String.join("、",completed.stream().map(ScopeRestarter::title).toList())+"。";
            return prefix+switch(code) {
                case ROOT_UNAVAILABLE -> "未找到 root 服务。";
                case ROOT_DENIED -> "未获得 root 权限，请检查 KernelSU 对「" + BuildConfig.MODULE_NAME + "」的授权。";
                case TARGET_UNAVAILABLE -> title(target)+"进程不可用，操作已停止。";
                case TIMEOUT -> title(target)+"重启结果未确认，操作已停止。请检查状态后再试。";
                default -> title(target)+"重启未完成，请检查设备状态。";
            };
        }
        public String message(Context context) {
            if (code == Code.SUCCESS) {
                if (completed.equals(List.of("reboot"))) return SettingsCatalog.displayLabel(context, message());
                if (completed.equals(Action.STANDARD.targets)) {
                    return LocalizedText.fromModule(context, R.string.scope_standard_restarted,
                            "%1$s已重启。SIM PIN 开机验证仍需完整重启手机。", names(context, completed));
                }
                String restarted = LocalizedText.fromModule(context, R.string.scope_processed, "已处理%1$s。", names(context, completed));
                return restarted + (completed.contains("engine")
                        ? SettingsCatalog.displayLabel(context, "多彩引擎由系统按需启动。") : "");
            }
            String prefix = completed.isEmpty() ? "" : LocalizedText.fromModule(context,
                    R.string.scope_completed, "已完成：%1$s。", names(context, completed));
            String scope = SettingsCatalog.displayLabel(context, title(target));
            return prefix + switch (code) {
                case ROOT_UNAVAILABLE -> SettingsCatalog.displayLabel(context, "未找到 root 服务。");
                case ROOT_DENIED -> LocalizedText.fromModule(context, R.string.upstream_root_denied,
                        "未获得 root 权限，请检查 KernelSU 对「%1$s」的授权。", BuildConfig.MODULE_NAME);
                case TARGET_UNAVAILABLE -> LocalizedText.fromModule(context, R.string.scope_target_unavailable, "%1$s进程不可用，操作已停止。", scope);
                case TIMEOUT -> LocalizedText.fromModule(context, R.string.scope_timeout, "%1$s重启结果未确认，操作已停止。请检查状态后再试。", scope);
                default -> LocalizedText.fromModule(context, R.string.scope_restart_failed, "%1$s重启未完成，请检查设备状态。", scope);
            };
        }
    }
    public static String title(String target) {
        return switch(target) { case "systemui" -> "系统界面"; case "phone" -> "电话服务"; case "settings" -> "系统设置";
            case "launcher" -> "系统桌面"; case "engine" -> "多彩引擎"; case "reboot" -> "手机"; default -> "作用域"; };
    }
    private static String names(Context context, List<String> targets) {
        return String.join(LocalizedText.fromModule(context, R.string.scope_separator, "、"),
                targets.stream().map(target -> SettingsCatalog.displayLabel(context, title(target))).toList());
    }
    public static Outcome restart(File cache,String script,int userId) {
        return restart(cache,script,userId,Action.STANDARD);
    }
    public static Outcome restart(File cache,String script,int userId,Action action) {
        File output=null; Process process=null;
        try {
            if(userId<0) return failure(Code.FAILED);
            output=File.createTempFile("scope-restart-",".log",cache);
            // An authorization granted after this request expires must never execute a late kill.
            String input="request_deadline="+(System.currentTimeMillis()/1000+45)+"\ntarget_user="+userId
                    +"\noperation="+action.name()+"\n"+script;
            try { process=new ProcessBuilder("su","-c",input).redirectErrorStream(true).redirectOutput(output).start(); }
            catch(IOException unavailable) { return failure(Code.ROOT_UNAVAILABLE); }
            process.getOutputStream().close();
            if(!process.waitFor(60,TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return interrupted(Code.TIMEOUT,readOutput(output),action);
            }
            return parse(process.exitValue(),readOutput(output),action);
        } catch(InterruptedException interrupted) {
            if(process!=null && process.isAlive()) process.destroyForcibly();
            Thread.currentThread().interrupt(); return interrupted(Code.FAILED,readOutput(output),action);
        }
        catch(IOException | RuntimeException failed) { return interrupted(Code.FAILED,readOutput(output),action); }
        finally { if(process!=null && process.isAlive()) process.destroyForcibly(); if(output!=null) output.delete(); }
    }
    static Outcome failure(Code code) { return new Outcome(code,"",List.of()); }
    private static String readOutput(File output) {
        if(output==null) return "";
        try(FileInputStream stream=new FileInputStream(output)) { return new String(stream.readNBytes(8192),StandardCharsets.UTF_8); }
        catch(IOException failure) { return ""; }
    }
    static Outcome interrupted(Code code,String output) {
        return interrupted(code,output,Action.STANDARD);
    }
    private static Outcome interrupted(Code code,String output,Action action) {
        StringBuilder prefix=new StringBuilder(); List<String> completed=List.of();
        // A killed writer may leave a half record: only newline-terminated records are evidence.
        int end=output.lastIndexOf('\n');
        if(end>=0) for(String line:output.substring(0,end).split("\\R")) {
            if(line.startsWith("COLOROS_SCOPE_ERROR ") || line.equals("COLOROS_SCOPES_DONE")) break;
            prefix.append(line).append('\n');
            Outcome candidate=parse(12,prefix+"COLOROS_SCOPE_ERROR all "+code.name()+"\n",action);
            if(candidate.code()!=code || candidate.completed().size()<completed.size()) break;
            completed=candidate.completed();
        }
        return new Outcome(code,completed.size()<action.targets.size()?action.targets.get(completed.size()):"",completed);
    }
    static Outcome parse(int exit,String output) {
        return parse(exit,output,Action.STANDARD);
    }
    static Outcome parse(int exit,String output,Action action) {
        List<String> targets=action.targets;
        List<String> completed=new ArrayList<>();
        String[] lines=output.trim().split("\\R");
        boolean marker=false;
        // Parse a strict ordered transcript; earlier root-manager output is not trusted as completion.
        for(int i=0;i<lines.length;i++) {
            String line=lines[i];
            if(line.startsWith("COLOROS_SCOPE_OK ")) {
                marker=true; String[] p=line.split(" ");
                if(p.length!=4 || completed.size()>=targets.size() || !targets.get(completed.size()).equals(p[1])) return failure(Code.FAILED);
                if(!p[2].matches("[0-9]{1,10}") || !p[3].matches("[0-9]{1,10}")) return failure(Code.FAILED);
                long old=Long.parseLong(p[2]),next=Long.parseLong(p[3]);
                boolean deferred="engine".equals(p[1]) && next==0 && old!=1;
                boolean reboot="reboot".equals(p[1]) && old==0 && next==0;
                if(!deferred && !reboot && (next<=1 || old==next || (old<=1 && !(old==0 && "settings".equals(p[1]))))) return failure(Code.FAILED);
                completed.add(p[1]);
            } else if(line.startsWith("COLOROS_SCOPE_ERROR ")) {
                String[] p=line.split(" ");
                if(i!=lines.length-1 || exit==0 || p.length!=3 || !(targets.contains(p[1])||"all".equals(p[1]))) return failure(Code.FAILED);
                Code code; try { code=Code.valueOf(p[2]); } catch(IllegalArgumentException bad) { return failure(Code.FAILED); }
                if(code==Code.SUCCESS || code==Code.ROOT_UNAVAILABLE) return failure(Code.FAILED);
                return new Outcome(code,p[1],completed);
            } else if("COLOROS_SCOPES_DONE".equals(line)) {
                return i==lines.length-1 && exit==0 && completed.equals(targets) ? new Outcome(Code.SUCCESS,"",completed) : failure(Code.FAILED);
            } else if(marker || line.startsWith("COLOROS_")) return failure(Code.FAILED);
        }
        return new Outcome(exit!=0 && !marker ? Code.ROOT_DENIED:Code.FAILED,"",completed);
    }
}
