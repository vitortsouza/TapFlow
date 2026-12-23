package br.com.tapflow.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** Helpers de UI programática (sem XML, sem libs de componente). */
object Ui {

    val BG = 0xFF101014.toInt()
    val CARD = 0xFF1B1B22.toInt()
    val CARD2 = 0xFF23232C.toInt()
    val FG = 0xFFEDEDF2.toInt()
    val MUTED = 0xFF9A9AA8.toInt()
    val ACCENT = 0xFF5BD1A6.toInt()
    val DANGER = 0xFFFF6B6B.toInt()

    fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    fun sp(ctx: Context, v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, ctx.resources.displayMetrics)

    fun tv(ctx: Context, text: String, sizeSp: Float = 14f, color: Int = FG, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            this.text = text
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            includeFontPadding = false
        }

    fun rounded(color: Int, radiusDp: Float, ctx: Context, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setColor(color)
            if (strokeColor != null) setStroke(dp(ctx, 1f), strokeColor)
        }

    fun btn(
        ctx: Context,
        label: String,
        primary: Boolean = false,
        danger: Boolean = false,
        onClick: () -> Unit
    ): TextView = tv(ctx, label, 14f, if (primary) BG else if (danger) DANGER else FG, true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(ctx, 48f)
        background = rounded(
            when {
                primary -> ACCENT
                danger -> 0xFF2A1A1E.toInt()
                else -> CARD2
            }, 12f, ctx, if (primary) null else 0x22FFFFFF
        )
        setPadding(dp(ctx, 16f), dp(ctx, 11f), dp(ctx, 16f), dp(ctx, 11f))
        isClickable = true
        setOnClickListener { onClick() }
    }

    fun card(ctx: Context, vararg children: View): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(CARD, 16f, ctx, 0x1AFFFFFF)
            setPadding(dp(ctx, 16f), dp(ctx, 14f), dp(ctx, 16f), dp(ctx, 14f))
            children.forEach { addView(it, matchWrap()) }
        }

    fun column(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
    }

    fun row(ctx: Context, gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity
        }

    fun matchWrap(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    fun wrap(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    fun spacer(ctx: Context, heightDp: Float): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(ctx, heightDp))
    }

    fun divider(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(0x1AFFFFFF)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1f)).apply {
            topMargin = dp(ctx, 10f)
            bottomMargin = dp(ctx, 10f)
        }
    }

    fun dialogTheme(): Int = android.R.style.Theme_Material_Dialog_Alert
}
