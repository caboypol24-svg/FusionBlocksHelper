package com.helper.fusionblocks

import kotlin.math.abs

/**
 * Finds the best placement order and coordinates for up to 3 candidate blocks
 * on an N×N Fusion Blocks grid (default 8×8).
 */
class BlockPlacementSolver {

    private data class SearchResult(
        val score: Double,
        val steps: List<PlacementHint>
    )

    fun solve(board: Array<BooleanArray>, pieces: List<BlockPiece>): List<PlacementHint> {
        if (pieces.isEmpty()) return emptyList()
        val best = dfs(board, pieces, emptyList(), 0.0)
        return best?.steps ?: emptyList()
    }

    private fun dfs(
        board: Array<BooleanArray>,
        remaining: List<BlockPiece>,
        soFar: List<PlacementHint>,
        accBonus: Double
    ): SearchResult? {
        if (remaining.isEmpty()) {
            return SearchResult(evaluateBoard(board) + accBonus, soFar)
        }

        val n = board.size
        var bestResult: SearchResult? = null

        for (i in remaining.indices) {
            val piece = remaining[i]
            val nextRemaining = remaining.filterIndexed { idx, _ -> idx != i }
            val candidates = mutableListOf<Triple<Int, Int, Double>>()

            for (r in 0..(n - piece.rows)) {
                for (c in 0..(n - piece.cols)) {
                    if (canPlace(board, piece, r, c)) {
                        val (nextBoard, cleared) = placeAndClear(board, piece, r, c)
                        val quickScore = evaluateBoard(nextBoard) + cleared * 120.0
                        candidates.add(Triple(r, c, quickScore))
                    }
                }
            }

            // Beam width keeps solving instantaneous on mobile CPUs
            val topCandidates = candidates.sortedByDescending { it.third }.take(6)

            for ((r, c, _) in topCandidates) {
                val (nextBoard, cleared) = placeAndClear(board, piece, r, c)
                val step = PlacementHint(
                    slotIndex = piece.slotIndex,
                    row = r,
                    col = c,
                    cells = piece.cells,
                    clearsLines = cleared
                )
                val lineBonus = if (cleared >= 2) cleared * 180.0 else cleared * 95.0
                val res = dfs(nextBoard, nextRemaining, soFar + step, accBonus + lineBonus)
                if (res != null && (bestResult == null || res.score > bestResult!!.score)) {
                    bestResult = res
                }
            }
        }

        return bestResult
    }

    private fun canPlace(board: Array<BooleanArray>, piece: BlockPiece, row: Int, col: Int): Boolean {
        for (dr in 0 until piece.rows) {
            for (dc in 0 until piece.cols) {
                if (piece.cells[dr][dc] && board[row + dr][col + dc]) return false
            }
        }
        return true
    }

    private fun placeAndClear(
        board: Array<BooleanArray>,
        piece: BlockPiece,
        row: Int,
        col: Int
    ): Pair<Array<BooleanArray>, Int> {
        val n = board.size
        val next = Array(n) { r -> board[r].clone() }

        for (dr in 0 until piece.rows) {
            for (dc in 0 until piece.cols) {
                if (piece.cells[dr][dc]) next[row + dr][col + dc] = true
            }
        }

        val fullRows = (0 until n).filter { r -> (0 until n).all { c -> next[r][c] } }
        val fullCols = (0 until n).filter { c -> (0 until n).all { r -> next[r][c] } }

        for (r in fullRows) {
            for (c in 0 until n) next[r][c] = false
        }
        for (c in fullCols) {
            for (r in 0 until n) next[r][c] = false
        }

        return Pair(next, fullRows.size + fullCols.size)
    }

    private fun evaluateBoard(board: Array<BooleanArray>): Double {
        val n = board.size
        var emptyCells = 0
        var isolatedHoles = 0
        var transitions = 0
        var nearFullLines = 0

        for (r in 0 until n) {
            var filledInRow = 0
            for (c in 0 until n) {
                val occ = board[r][c]
                if (!occ) {
                    emptyCells++
                    val blockedNeighbors = listOf(
                        r == 0 || board[r - 1][c],
                        r == n - 1 || board[r + 1][c],
                        c == 0 || board[r][c - 1],
                        c == n - 1 || board[r][c + 1]
                    ).count { it }
                    if (blockedNeighbors == 4) isolatedHoles++
                } else {
                    filledInRow++
                }
                if (c < n - 1 && occ != board[r][c + 1]) transitions++
                if (r < n - 1 && occ != board[r + 1][c]) transitions++
            }
            if (filledInRow == n - 1) nearFullLines++
        }

        for (c in 0 until n) {
            val filledInCol = (0 until n).count { r -> board[r][c] }
            if (filledInCol == n - 1) nearFullLines++
        }

        // Reward open space and almost-complete lines; penalize fragmentation and trapped holes
        return (emptyCells * 6.0) +
            (nearFullLines * 14.0) -
            (isolatedHoles * 32.0) -
            (transitions * 1.8) -
            abs(transitions - n) * 0.2
    }
}
