package cn.mianyu.asmr.translation

import java.text.Normalizer
import java.util.PriorityQueue

/**
 * The bundled joint BPE vocabulary is in merge-priority order, except for the
 * three special tokens. It has no user-defined symbols or byte fallback.
 */
internal class JapanesePieces(private val vocab: List<String>) {
    init {
        require(vocab.size==65001 && vocab.first()=="</s>" && vocab[1]=="<unk>" && vocab.last()=="<pad>")
    }
    private val ids=HashMap<String, Int>(90000).apply {
        for (i in 2 until vocab.lastIndex) put(vocab[i], i)
    }

    private class Symbol(val index: Int, var word: String) {
        var prev: Symbol?=null
        var next: Symbol?=null
    }
    private data class Pairing(val rank: Int, val left: Symbol, val right: Symbol)

    fun encode(raw:String):IntArray? {
        val normalized=Normalizer.normalize(raw,Normalizer.Form.NFKC)
            .replace(whitespace," ").trim()
        if (normalized.length !in 1..512) return null
        val s="▁"+normalized.replace(' ','▁')
        val candidates=PriorityQueue(compareBy<Pairing> { it.rank }.thenBy { it.left.index })
        fun join(left:Symbol?,right:Symbol?) {
            if (left==null || right==null) return
            val id=ids[left.word+right.word] ?: return
            candidates.add(Pairing(id,left,right))
        }
        val head=Symbol(-1,"")
        var tail=head
        var pos=0
        while (pos<s.length) {
            val end=pos+Character.charCount(s.codePointAt(pos))
            val part=Symbol(pos,s.substring(pos,end))
            part.prev=tail
            tail.next=part
            if (tail!==head) join(tail,part)
            tail=part
            pos=end
        }
        while (candidates.isNotEmpty()) {
            val (id,left,right)=candidates.poll() ?: break
            if (left.next!==right || left.word+right.word!=vocab[id]) continue
            left.word=vocab[id]
            left.next=right.next
            left.next?.prev=left
            right.next=null
            right.prev=null
            if (left.prev!==head) join(left.prev,left)
            join(left,left.next)
        }
        val tokens=IntArray(128)
        var size=0
        var part=head.next
        while (part!=null) {
            if (size>=tokens.lastIndex) return null
            val id=ids[part.word] ?: 1
            // SentencePiece coalesces successive unknown symbols into one token.
            if (id!=1 || size==0 || tokens[size-1]!=1) tokens[size++]=id
            part=part.next
        }
        if (size==0 || (size==1 && tokens[0]==1)) return null
        tokens[size++]=0
        return tokens.copyOf(size)
    }

    fun decode(tokens:IntArray):String? {
        if (tokens.isEmpty() || tokens.any { it !in 2 until vocab.lastIndex }) return null
        return buildString { for (id in tokens) append(vocab[id]) }
            .replace('▁',' ').trim().takeIf { it.isNotEmpty() }
    }

    private companion object {
        val whitespace=Regex("""[\s\p{Z}]+""")
    }
}
