package com.aumakua.app.engine

import com.aumakua.app.core.AppError

/** Batch and permalink Preview must agree: saved login never skips public extraction. */
object PostResolution {
    fun resolve(publicPost: () -> PostInfo, permittedFallback: (() -> PostInfo)?): PostInfo = try {
        publicPost()
    } catch (error: AppError) {
        if (permittedFallback != null && (error == AppError.LoginRequired || error == AppError.PrivateContent ||
                error == AppError.Deleted || error == AppError.NotFound || error is AppError.Unknown ||
                error is AppError.PublicAccessBlocked)) permittedFallback() else throw error
    }
}
