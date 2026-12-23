package io.github.dshrezver2004.phone;

import java.util.*;
import static io.github.dshrezver2004.phone.Smoke.check;

/** Same menu state used by Android. No HTTP, permissions or environment fixtures. */
final class NavigationCheck {
    static class Page {int offset;boolean expanded,visible;}
    public static void main(String[] args) {
        MenuStack<Page> path=new MenuStack<>(p->p.visible=true,p->p.visible=false,p->p.visible=false);
        Page drawer=new Page(),settings=new Page(),help=new Page(),backup=new Page(),form=new Page();
        path.push(drawer);path.push(settings);settings.offset=143;settings.expanded=true;
        path.push(help);check(!settings.visible);path.back();check(path.top()==settings&&settings.visible);
        path.push(backup);path.closed(help);check(path.top()==backup);
        path.closed(backup);check(path.top()==settings&&settings.visible);
        int[] writes={0};
        path.push(form);path.back();
        check(!path.accept(form,()->writes[0]++));check(writes[0]==0&&path.top()==settings);
        Page form2=new Page();path.push(form2);
        check(path.accept(form2,()->writes[0]++));path.closed(form2);
        check(path.top()==settings&&settings.offset==143&&settings.expanded&&writes[0]==1);
        path.back();check(path.top()==drawer);path.back();check(!path.back());
        check("远程对话".equals(EyeActions.title(false,false))&&"远程接管".equals(EyeActions.title(false,true))
              &&"独立聊天".equals(EyeActions.title(true,false)));
        System.out.println("PASS nested navigation, Back and stale callback guard, save updates once, three fixed mode titles");
    }
}
