package io.github.dshrezver2004.phone;

import android.content.Context;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.widget.TextView;
import io.noties.markwon.*;
import io.noties.markwon.ext.tables.TablePlugin;
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin;
import io.noties.markwon.ext.latex.JLatexMathPlugin;
import io.noties.markwon.inlineparser.MarkwonInlineParserPlugin;
import org.commonmark.node.*;
import java.util.*;
import java.util.regex.*;
import static io.github.dshrezver2004.phone.Palette.*;

/** Native, offline text spans only. No HTML, image downloads, or automatic link launches. */
final class Markdown {
    private final Markwon render;
    private static final Pattern WORDS=Pattern.compile(
        "(?m)(//[^\\n]*|#[^\\n]*)|(\"(?:[^\"\\\\\\n]++|\\\\.)*+\"|'[^'\\n]*')|\\b(def|class|function|const|let|var|public|private|void|return|if|else|for|while|true|false|null|import|from|async|await|SELECT|FROM|WHERE|int|String|new|static)\\b|\\b[0-9]+\\b");
    static CharSequence syntax(String language,String code){
        if(code.length()>48000)return code;
        SpannableString out=new SpannableString(code);
        Matcher m=WORDS.matcher(code);
        int count=0;
        while(m.find()&&count++<1700){
            int color=m.group(1)!=null?DIM:m.group(2)!=null?MOSS:m.group(3)!=null?RED:0xff75510b;
            out.setSpan(new ForegroundColorSpan(color),m.start(),m.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out;
    }
    Markdown(Context context){
        float sp=context.getResources().getDisplayMetrics().scaledDensity;
        float dp=context.getResources().getDisplayMetrics().density;
        float px=sp*14;
        render=Markwon.builder(context)
            .usePlugin(MarkwonInlineParserPlugin.create())
            .usePlugin(TablePlugin.create(b->b.tableCellPadding(Math.round(dp*4)).tableBorderWidth(Math.max(1,Math.round(dp/2)))
                .tableBorderColor(EDGE).tableHeaderRowBackgroundColor(0x155f5648)))
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(JLatexMathPlugin.create(px,b->b.inlinesEnabled(true)))
            .usePlugin(new AbstractMarkwonPlugin(){
                @Override public void configureTheme(io.noties.markwon.core.MarkwonTheme.Builder t){
                    t.blockMargin(Math.round(dp*16)).headingTextSizeMultipliers(new float[]{1.22f,1.16f,1.1f,1.06f,1,1})
                        .headingBreakHeight(0).codeTextSize(Math.round(sp*12.5f)).codeBlockTextSize(Math.round(sp*12))
                        .codeBlockMargin(Math.round(dp*6));
                }
                @Override public void configureConfiguration(MarkwonConfiguration.Builder b){
                    b.syntaxHighlight(Markdown::syntax).linkResolver((v,url)->{
                        try{
                            java.net.URI u=new java.net.URI(url);
                            if(u.getHost()==null||u.getRawUserInfo()!=null||
                               !("https".equalsIgnoreCase(u.getScheme())||"http".equalsIgnoreCase(u.getScheme())))return;
                            v.getContext().startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(u.toASCIIString())).addCategory(android.content.Intent.CATEGORY_BROWSABLE));
                        }catch(java.net.URISyntaxException|RuntimeException e){
                            android.widget.Toast.makeText(v.getContext(),"无法打开链接",android.widget.Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }).build();
    }
    // Normalize the two display delimiters used by models, outside fenced code.
    static String formulas(String text){
        StringBuilder result=new StringBuilder();
        boolean code=false;
        for(String line:text.split("\n",-1)){
            if(line.trim().startsWith("~~~")||line.trim().startsWith("```"))code=!code;
            if(!code&&line.indexOf('`')<0)line=line.replace("\\[","$$").replace("\\]","$$").replace("\\(","$$").replace("\\)","$$");
            if(result.length()>0)result.append('\n');
            result.append(line);
        }
        return result.toString();
    }
    List<String> show(TextView text,String input){
        List<String> code=new ArrayList<>();
        if(input.length()>160000){text.setText(input);return code;}
        try{
            Node doc=render.parse(formulas(input));
            doc.accept(new AbstractVisitor(){
                @Override public void visit(FencedCodeBlock node){code.add(node.getLiteral());}
                @Override public void visit(IndentedCodeBlock node){code.add(node.getLiteral());}
            });
            SpannableString out=new SpannableString(render.render(doc));
            for(int i=1;i<out.length();i++)if(out.charAt(i)=='\n'&&out.charAt(i-1)=='\n')
                out.setSpan(new android.text.style.RelativeSizeSpan(.35f),i,i+1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            render.setParsedMarkdown(text,out);
        }catch(RuntimeException malformed){text.setText(input);}
        return code;
    }
}
