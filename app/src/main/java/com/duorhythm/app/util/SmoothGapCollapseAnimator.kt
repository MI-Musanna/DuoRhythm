package com.duorhythm.app.util

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.provider.Settings
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

class SmoothGapCollapseAnimator : DefaultItemAnimator() {

    init {
        removeDuration = 210L
        moveDuration = 260L
        addDuration = 210L
        changeDuration = 160L
        supportsChangeAnimations = false
    }

    private fun isAnimatorScalePositive(context: Context): Boolean {
        return try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) > 0f
        } catch (_: Throwable) {
            true
        }
    }

    private fun resetViewProps(view: View) {
        view.alpha = 1f
        view.translationX = 0f
        view.translationY = 0f
        view.scaleX = 1f
        view.scaleY = 1f
    }

    override fun animateRemove(holder: RecyclerView.ViewHolder): Boolean {
        val view = holder.itemView
        view.animate().cancel()
        dispatchRemoveStarting(holder)

        if (!isAnimatorScalePositive(view.context)) {
            resetViewProps(view)
            dispatchRemoveFinished(holder)
            return false
        }

        val isGrid = (view.parent as? RecyclerView)?.layoutManager is GridLayoutManager
        val anim = view.animate().alpha(0f).setDuration(removeDuration).setInterpolator(DecelerateInterpolator(1.6f))
        if (isGrid) {
            // In-place fade & gentle shrink so 2-column grid cards never slide into neighbors
            anim.scaleX(0.86f).scaleY(0.86f)
        } else {
            val slideOutX = (view.width.takeIf { it > 0 } ?: 320) * 0.30f
            anim.translationX(slideOutX).scaleY(0.88f)
        }

        anim.setListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                view.animate().setListener(null)
                resetViewProps(view)
                dispatchRemoveFinished(holder)
            }

            override fun onAnimationCancel(animation: Animator) {
                view.animate().setListener(null)
                resetViewProps(view)
                dispatchRemoveFinished(holder)
            }
        }).start()

        return false
    }

    override fun animateMove(
        holder: RecyclerView.ViewHolder,
        fromX: Int,
        fromY: Int,
        toX: Int,
        toY: Int
    ): Boolean {
        val view = holder.itemView
        val deltaX = toX - fromX
        val deltaY = toY - fromY
        if (deltaX == 0 && deltaY == 0) {
            dispatchMoveFinished(holder)
            return false
        }
        view.animate().cancel()
        if (!isAnimatorScalePositive(view.context)) {
            resetViewProps(view)
            dispatchMoveFinished(holder)
            return false
        }

        view.alpha = 1f
        view.translationX = -deltaX.toFloat()
        view.translationY = -deltaY.toFloat()
        dispatchMoveStarting(holder)

        view.animate()
            .translationX(0f)
            .translationY(0f)
            .setDuration(moveDuration)
            .setInterpolator(FastOutSlowInInterpolator())
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    view.animate().setListener(null)
                    resetViewProps(view)
                    dispatchMoveFinished(holder)
                }

                override fun onAnimationCancel(animation: Animator) {
                    view.animate().setListener(null)
                    resetViewProps(view)
                    dispatchMoveFinished(holder)
                }
            })
            .start()

        return false
    }
}
