/*
   Copyright 2012 Harri Smatt

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
 */

package fi.harism.curl;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;

public class CurlPage {

	public static final int SIDE_BACK = 2;
	public static final int SIDE_BOTH = 3;
	public static final int SIDE_FRONT = 1;

	private int mColorBack;
	private int mColorFront;
	private Bitmap mTextureBack;
	private Bitmap mTextureFront;
	private boolean mBorrowedBack;
	private boolean mBorrowedFront;
	private boolean mTexturesChanged;

	public CurlPage() {
		reset();
	}

	public int getColor(int side) {
		switch (side) {
		case SIDE_FRONT:
			return mColorFront;
		default:
			return mColorBack;
		}
	}

	private Bitmap getTexture(Bitmap bitmap, RectF textureRect) {
		textureRect.set(0f, 0f, 1f, 1f);
		return bitmap;
	}

	public Bitmap getTexture(RectF textureRect, int side) {
		switch (side) {
		case SIDE_FRONT:
			return getTexture(mTextureFront, textureRect);
		default:
			return getTexture(mTextureBack, textureRect);
		}
	}

	public boolean getTexturesChanged() {
		return mTexturesChanged;
	}

	public boolean hasBackTexture() {
		return !mTextureFront.equals(mTextureBack);
	}

	public void recycle() {
		if (!mBorrowedFront && mTextureFront != null && !mTextureFront.isRecycled()) {
			mTextureFront.recycle();
		}
		mBorrowedFront = false;
		mTextureFront = Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565);
		mTextureFront.eraseColor(mColorFront);
		if (!mBorrowedBack && mTextureBack != null && !mTextureBack.isRecycled()) {
			mTextureBack.recycle();
		}
		mBorrowedBack = false;
		mTextureBack = Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565);
		mTextureBack.eraseColor(mColorBack);
		mTexturesChanged = false;
	}

	public void reset() {
		mColorBack = Color.WHITE;
		mColorFront = Color.WHITE;
		recycle();
	}

	public void setColor(int color, int side) {
		switch (side) {
		case SIDE_FRONT:
			mColorFront = color;
			break;
		case SIDE_BACK:
			mColorBack = color;
			break;
		default:
			mColorFront = mColorBack = color;
			break;
		}
	}

	public void setTexture(Bitmap texture, int side) {
		setTextureInternal(texture, side, false);
	}

	public void setTextureBorrowed(Bitmap texture, int side) {
		setTextureInternal(texture, side, true);
	}

	private void setTextureInternal(Bitmap texture, int side, boolean borrowed) {
		if (texture == null) {
			texture = Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565);
			if (side == SIDE_BACK) {
				texture.eraseColor(mColorBack);
			} else {
				texture.eraseColor(mColorFront);
			}
			borrowed = false;
		}
		switch (side) {
		case SIDE_FRONT:
			if (!mBorrowedFront && mTextureFront != null
					&& mTextureFront != texture)
				mTextureFront.recycle();
			mTextureFront = texture;
			mBorrowedFront = borrowed;
			break;
		case SIDE_BACK:
			if (!mBorrowedBack && mTextureBack != null
					&& mTextureBack != texture)
				mTextureBack.recycle();
			mTextureBack = texture;
			mBorrowedBack = borrowed;
			break;
		case SIDE_BOTH:
			if (!mBorrowedFront && mTextureFront != null
					&& mTextureFront != texture)
				mTextureFront.recycle();
			if (!mBorrowedBack && mTextureBack != null
					&& mTextureBack != texture
					&& mTextureBack != mTextureFront)
				mTextureBack.recycle();
			mTextureFront = mTextureBack = texture;
			mBorrowedFront = mBorrowedBack = borrowed;
			break;
		}
		mTexturesChanged = true;
	}

}
